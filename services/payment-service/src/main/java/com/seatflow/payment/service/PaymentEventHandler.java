package com.seatflow.payment.service;

import com.seatflow.payment.domain.Payment;
import com.seatflow.payment.metrics.PaymentMetrics;
import com.seatflow.payment.domain.PaymentStatus;
import com.seatflow.payment.messaging.EventDeduplicator;
import com.seatflow.payment.messaging.Events.BookingCancelled;
import com.seatflow.payment.messaging.Events.PaymentFailed;
import com.seatflow.payment.messaging.Events.PaymentRefundFailed;
import com.seatflow.payment.messaging.Events.PaymentRefunded;
import com.seatflow.payment.messaging.Events.PaymentRequested;
import com.seatflow.payment.messaging.Events.PaymentSucceeded;
import com.seatflow.payment.messaging.OutboxService;
import com.seatflow.payment.messaging.Topics;
import com.seatflow.payment.service.PaymentService.RefundOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reacts to events. Each handler is ONE transaction: remember the event id, do the work, save the
 * answer in the outbox. If anything fails, all of it rolls back and Kafka retries the message.
 */
@Service
public class PaymentEventHandler {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventHandler.class);

    private final EventDeduplicator dedupe;
    private final PaymentService payments;
    private final OutboxService outbox;

    private final PaymentMetrics metrics;

    public PaymentEventHandler(EventDeduplicator dedupe, PaymentService payments, OutboxService outbox, PaymentMetrics metrics) {
        this.metrics = metrics;
        this.dedupe = dedupe;
        this.payments = payments;
        this.outbox = outbox;
    }

    @Transactional
    public void onPaymentRequested(String eventId, PaymentRequested event) {
        if (!dedupe.firstTime(eventId, Topics.PAYMENT_REQUESTED)) {
            log.info("payment.requested {} already handled, skipping", eventId);
            return;
        }
        if (payments.alreadyCharged(event.idempotencyKey())) {
            // A retry with a new event id but the same key. The first answer was saved in the outbox in
            // the same transaction as the payment, so it is already on its way: announcing again would
            // only duplicate it.
            log.info("payment.requested {} repeats key {}, already answered", eventId, event.idempotencyKey());
            return;
        }
        if (payments.isPastDeadline(event)) {
            // We picked this up too late (payment-service was down or far behind): the hold is ending
            // or over. Charging now would only lead to a refund, so answer "failed" and charge nothing.
            log.warn("payment.requested {} for booking {} arrived after its deadline {}; not charging",
                    eventId, event.bookingId(), event.payBy());
            outbox.add(Topics.PAYMENT_FAILED, event.bookingId(), new PaymentFailed(event.bookingId(), null,
                    PaymentService.TOO_LATE));
            metrics.record(PaymentMetrics.Outcome.TOO_LATE);
            return;
        }
        Payment payment = payments.charge(event);
        if (payment.getStatus() == PaymentStatus.FAILED) {
            outbox.add(Topics.PAYMENT_FAILED, event.bookingId(),
                    new PaymentFailed(event.bookingId(), payment.getId(), payment.getFailureReason()));
            metrics.record(PaymentMetrics.Outcome.FAILED);
        } else {
            outbox.add(Topics.PAYMENT_SUCCEEDED, event.bookingId(),
                    new PaymentSucceeded(event.bookingId(), payment.getId(), payment.getAmount()));
            metrics.record(PaymentMetrics.Outcome.SUCCEEDED);
        }
    }

    /** Only cancellations that took money (refundNeeded) matter here; everything else is ignored. */
    @Transactional
    public void onBookingCancelled(String eventId, BookingCancelled event) {
        if (!dedupe.firstTime(eventId, Topics.BOOKING_CANCELLED)) {
            log.info("booking.cancelled {} already handled, skipping", eventId);
            return;
        }
        if (!event.refundNeeded() || event.paymentId() == null) {
            return;
        }
        RefundOutcome outcome = payments.refund(event.bookingId(), event.paymentId(), event.reason());
        if (outcome.succeeded()) {
            outbox.add(Topics.PAYMENT_REFUNDED, event.bookingId(),
                    new PaymentRefunded(event.bookingId(), event.paymentId(), outcome.refundId()));
        } else {
            outbox.add(Topics.PAYMENT_REFUND_FAILED, event.bookingId(),
                    new PaymentRefundFailed(event.bookingId(), event.paymentId(), outcome.failureReason()));
        }
    }
}
