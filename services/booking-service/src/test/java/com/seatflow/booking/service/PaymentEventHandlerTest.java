package com.seatflow.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seatflow.booking.metrics.BookingMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingStation;
import com.seatflow.booking.domain.BookingStatus;
import com.seatflow.booking.domain.RefundStatus;
import com.seatflow.booking.domain.SlotStation;
import com.seatflow.booking.domain.StationState;
import com.seatflow.booking.messaging.EventDeduplicator;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.messaging.OutboxService;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.repository.BookingRepository;
import com.seatflow.booking.repository.BookingStationRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

/** How the booking reacts to payment-service's answers, with the database and Kafka replaced by mocks. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentEventHandlerTest {

    private static final long SLOT_ID = 500L;

    @Mock
    private EventDeduplicator dedupe;
    @Mock
    private BookingRepository bookings;
    @Mock
    private BookingStationRepository bookingStations;
    @Mock
    private SlotStationRepository slotStations;
    @Mock
    private OutboxService outbox;
    @Mock
    private BookingEventFactory eventFactory;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-10T10:00:00Z"));
    private PaymentEventHandler handler;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private double count(String name, String outcome) {
        var counter = outcome == null ? meters.find(name).counter() : meters.find(name).tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    @BeforeEach
    void setUp() {
        handler = new PaymentEventHandler(dedupe, bookings, bookingStations, slotStations, outbox, eventFactory, clock,
                new BookingMetrics(meters));
        when(dedupe.firstTime(any(), any())).thenReturn(true);
    }

    /** A booking that is waiting for the payment answer, with two stations held for it. */
    private Booking processing(List<SlotStation> ownedOut) {
        Booking b = new Booking(7L, SLOT_ID, new BigDecimal("250.00"), clock.instant().plus(Duration.ofMinutes(2)),
                clock.instant());
        ReflectionTestUtils.setField(b, "id", 10L);
        b.startPayment(clock.instant().plus(Duration.ofMinutes(2)), clock.instant());
        ownedOut.add(station(1, b));
        ownedOut.add(station(2, b));
        when(bookings.findByIdForUpdate(10L)).thenReturn(Optional.of(b));
        when(slotStations.lockByBooking(10L)).thenReturn(ownedOut);
        when(bookingStations.findByBookingId(10L)).thenReturn(List.of(
                new BookingStation(10L, 1L, "PC-01", "STANDARD", new BigDecimal("100.00")),
                new BookingStation(10L, 2L, "PC-02", "STANDARD", new BigDecimal("150.00"))));
        return b;
    }

    private SlotStation station(long id, Booking b) {
        SlotStation s = new SlotStation(SLOT_ID, id, "PC-0" + id, "STANDARD", 1, (int) id, new BigDecimal("100.00"));
        s.hold(b.getId(), b.getHoldExpiresAt());
        return s;
    }

    private static Events.PaymentSucceeded succeeded() {
        return new Events.PaymentSucceeded(10L, 77L, new BigDecimal("250.00"));
    }

    @Test
    void paymentSucceededInTimeConfirmsTheBookingAndBooksTheStations() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);

        handler.onPaymentSucceeded("e1", succeeded());

        assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(b.getTicketCode()).startsWith("SF-");
        assertThat(b.getPaymentId()).isEqualTo(77L);
        assertThat(owned).allSatisfy(s -> assertThat(s.getStatus()).isEqualTo(StationState.BOOKED));
        verify(outbox).add(eq(Topics.BOOKING_CONFIRMED), eq(10L), any());
        assertThat(count("seatflow.bookings.finished", "confirmed")).isEqualTo(1);
    }

    @Test
    void aRepeatedEventIsIgnored() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        when(dedupe.firstTime("e1", Topics.PAYMENT_SUCCEEDED)).thenReturn(false);

        handler.onPaymentSucceeded("e1", succeeded());

        assertThat(b.getStatus()).isEqualTo(BookingStatus.PAYMENT_PROCESSING);
        verify(outbox, never()).add(any(), any(), any());
    }

    @Test
    void aSecondSuccessEventForAConfirmedBookingChangesNothing() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        handler.onPaymentSucceeded("e1", succeeded());

        handler.onPaymentSucceeded("e2", succeeded());   // a different event id, same payment

        assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        verify(outbox, org.mockito.Mockito.times(1)).add(any(), any(), any());
        assertThat(count("seatflow.bookings.finished", "confirmed")).as("counted once, not again").isEqualTo(1);
    }

    @Test
    void paymentThatArrivesAfterTheBookingExpiredIsRefunded() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        b.expire(clock.instant());
        owned.forEach(SlotStation::release);

        handler.onPaymentSucceeded("e1", succeeded());

        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(b.getPaymentId()).isEqualTo(77L);
        assertThat(b.getRefundStatus()).isEqualTo(RefundStatus.PENDING);
        verify(eventFactory).cancelled(b, true);
        verify(outbox).add(eq(Topics.BOOKING_CANCELLED), eq(10L), any());
    }

    @Test
    void paymentThatArrivesAfterTheHoldRanOutButBeforeTheJobWasStillRefunded() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        clock.advance(Duration.ofMinutes(3));   // past the stretched hold, expiry job has not run yet

        handler.onPaymentSucceeded("e1", succeeded());

        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(owned).allSatisfy(s -> assertThat(s.getStatus()).isEqualTo(StationState.AVAILABLE));
        assertThat(b.getRefundStatus()).isEqualTo(RefundStatus.PENDING);
        verify(outbox).add(eq(Topics.BOOKING_CANCELLED), eq(10L), any());
        assertThat(count("seatflow.bookings.finished", "expired")).isEqualTo(1);
        assertThat(count("seatflow.bookings.finished", "confirmed")).isZero();
    }

    @Test
    void paymentThatArrivesAfterTheCustomerCancelledIsRefunded() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        b.cancel("CUSTOMER", clock.instant());
        owned.forEach(SlotStation::release);

        handler.onPaymentSucceeded("e1", succeeded());

        assertThat(b.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(b.getRefundStatus()).isEqualTo(RefundStatus.PENDING);
        verify(outbox).add(eq(Topics.BOOKING_CANCELLED), eq(10L), any());
    }

    @Test
    void aLostStationMeansTheMoneyGoesBack() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        owned.remove(1);   // someone else took one station after the hold ran out

        handler.onPaymentSucceeded("e1", succeeded());

        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(b.getRefundStatus()).isEqualTo(RefundStatus.PENDING);
    }

    @Test
    void paymentFailedCancelsTheBookingReleasesTheStationsAndTellsTheCustomer() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);

        handler.onPaymentFailed("e1", new Events.PaymentFailed(10L, 78L, "declined"));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(b.getCancelReason()).isEqualTo("PAYMENT_FAILED");
        assertThat(owned).allSatisfy(s -> assertThat(s.getStatus()).isEqualTo(StationState.AVAILABLE));
        verify(eventFactory).cancelled(b, false);
        verify(outbox).add(eq(Topics.BOOKING_CANCELLED), eq(10L), any());
        assertThat(count("seatflow.bookings.finished", "payment_failed")).isEqualTo(1);
    }

    @Test
    void paymentFailedForABookingThatAlreadyEndedChangesNothing() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);
        b.expire(clock.instant());

        handler.onPaymentFailed("e1", new Events.PaymentFailed(10L, 78L, "declined"));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        verify(outbox, never()).add(any(), any(), any());
        assertThat(count("seatflow.bookings.finished", "payment_failed")).isZero();
    }

    @Test
    void refundResultsAreRecordedOnTheBooking() {
        List<SlotStation> owned = new java.util.ArrayList<>();
        Booking b = processing(owned);

        handler.onRefunded("e1", new Events.PaymentRefunded(10L, 77L, 1L));
        assertThat(b.getRefundStatus()).isEqualTo(RefundStatus.REFUNDED);

        handler.onRefundFailed("e2", new Events.PaymentRefundFailed(10L, 77L, "nope"));
        assertThat(b.getRefundStatus()).isEqualTo(RefundStatus.REFUND_FAILED);
    }
}
