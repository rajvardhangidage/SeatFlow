package com.seatflow.booking.service;

import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingStatus;
import com.seatflow.booking.domain.RefundStatus;
import com.seatflow.booking.domain.SlotStation;
import com.seatflow.booking.messaging.EventDeduplicator;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.messaging.OutboxService;
import com.seatflow.booking.metrics.BookingMetrics;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.repository.BookingRepository;
import com.seatflow.booking.repository.BookingStationRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reacts to what payment-service reports. Every method runs in ONE transaction that
 *  1. ignores the event if its id was seen before (Kafka may deliver twice),
 *  2. locks the booking, then its stations (same lock order as everywhere else),
 *  3. changes them and saves any follow-up event in the outbox.
 */
@Service
public class PaymentEventHandler {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventHandler.class);

    private final EventDeduplicator dedupe;
    private final BookingRepository bookings;
    private final BookingStationRepository bookingStations;
    private final SlotStationRepository slotStations;
    private final OutboxService outbox;
    private final BookingEventFactory eventFactory;
    private final Clock clock;

    private final BookingMetrics metrics;

    public PaymentEventHandler(EventDeduplicator dedupe, BookingRepository bookings,
                               BookingStationRepository bookingStations, SlotStationRepository slotStations,
                               OutboxService outbox, BookingEventFactory eventFactory, Clock clock,
                               BookingMetrics metrics) {
        this.metrics = metrics;
        this.dedupe = dedupe;
        this.bookings = bookings;
        this.bookingStations = bookingStations;
        this.slotStations = slotStations;
        this.outbox = outbox;
        this.eventFactory = eventFactory;
        this.clock = clock;
    }

    @Transactional
    public void onPaymentSucceeded(String eventId, Events.PaymentSucceeded event) {
        if (!dedupe.firstTime(eventId, Topics.PAYMENT_SUCCEEDED)) {
            return;
        }
        Booking b = bookings.findByIdForUpdate(event.bookingId()).orElse(null);
        if (b == null) {
            log.warn("payment.succeeded for unknown booking {}", event.bookingId());
            return;
        }
        Instant now = clock.instant();
        if (b.getStatus() == BookingStatus.CONFIRMED) {
            return;   // already confirmed: nothing more to do
        }
        List<SlotStation> owned = slotStations.lockByBooking(b.getId());
        boolean holdIntact = b.getStatus() == BookingStatus.PAYMENT_PROCESSING && b.getHoldExpiresAt().isAfter(now)
                && owned.size() == bookingStations.findByBookingId(b.getId()).size();
        if (holdIntact) {
            owned.forEach(SlotStation::book);
            b.confirm(TicketCodes.next(), event.paymentId(), now);
            metrics.finished(BookingMetrics.Outcome.CONFIRMED);
            outbox.add(Topics.BOOKING_CONFIRMED, b.getId(), eventFactory.confirmed(b));
            return;
        }
        // Money was taken, but the hold ran out or the booking was cancelled meanwhile: pay it back.
        if (event.paymentId().equals(b.getPaymentId()) && b.getRefundStatus() != RefundStatus.NONE) {
            return;   // refund already asked for
        }
        if (b.isOpen()) {
            b.expire(now);
            metrics.finished(BookingMetrics.Outcome.EXPIRED);
            owned.forEach(SlotStation::release);
        }
        b.attachPayment(event.paymentId(), now);
        b.markRefund(RefundStatus.PENDING, now);
        outbox.add(Topics.BOOKING_CANCELLED, b.getId(), eventFactory.cancelled(b, true));
    }

    @Transactional
    public void onPaymentFailed(String eventId, Events.PaymentFailed event) {
        if (!dedupe.firstTime(eventId, Topics.PAYMENT_FAILED)) {
            return;
        }
        Booking b = bookings.findByIdForUpdate(event.bookingId()).orElse(null);
        if (b == null || !b.isOpen()) {
            return;   // already expired, cancelled or confirmed: a failed payment changes nothing
        }
        Instant now = clock.instant();
        b.cancel("PAYMENT_FAILED", now);
        metrics.finished(BookingMetrics.Outcome.PAYMENT_FAILED);
        slotStations.lockByBooking(b.getId()).forEach(SlotStation::release);
        outbox.add(Topics.BOOKING_CANCELLED, b.getId(), eventFactory.cancelled(b, false));
    }

    @Transactional
    public void onRefunded(String eventId, Events.PaymentRefunded event) {
        if (!dedupe.firstTime(eventId, Topics.PAYMENT_REFUNDED)) {
            return;
        }
        bookings.findByIdForUpdate(event.bookingId()).ifPresent(b -> b.markRefund(RefundStatus.REFUNDED, clock.instant()));
    }

    @Transactional
    public void onRefundFailed(String eventId, Events.PaymentRefundFailed event) {
        if (!dedupe.firstTime(eventId, Topics.PAYMENT_REFUND_FAILED)) {
            return;
        }
        log.warn("Refund failed for booking {}: {}", event.bookingId(), event.reason());
        bookings.findByIdForUpdate(event.bookingId())
                .ifPresent(b -> b.markRefund(RefundStatus.REFUND_FAILED, clock.instant()));
    }
}
