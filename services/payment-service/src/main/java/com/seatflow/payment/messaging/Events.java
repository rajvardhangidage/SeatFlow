package com.seatflow.payment.messaging;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The event payloads. Times are ISO-8601 text. Services never share classes: each keeps its own copy. */
public final class Events {

    private Events() {
    }

    /**
     * booking -> payment: please charge this booking.
     * payBy: do not start the charge after this moment (the hold is about to end). Null in events
     * written before phase 4, which then have no deadline.
     */
    public record PaymentRequested(Long bookingId, Long userId, BigDecimal amount, String method,
                                   String simulate, String idempotencyKey, Instant payBy) {
        /** An event written before payBy existed: no deadline. */
        public PaymentRequested(Long bookingId, Long userId, BigDecimal amount, String method,
                                String simulate, String idempotencyKey) {
            this(bookingId, userId, amount, method, simulate, idempotencyKey, null);
        }
    }

    public record PaymentSucceeded(Long bookingId, Long paymentId, BigDecimal amount) {
    }

    public record PaymentFailed(Long bookingId, Long paymentId, String reason) {
    }

    public record PaymentRefunded(Long bookingId, Long paymentId, Long refundId) {
    }

    public record PaymentRefundFailed(Long bookingId, Long paymentId, String reason) {
    }

    public record BookingConfirmed(Long bookingId, Long userId, String email, String ticketCode, String zoneName,
                                   String gameTitle, String startTime, List<String> stations,
                                   BigDecimal totalAmount) {
    }

    /** paymentId is set and refundNeeded is true when money was taken and must go back. */
    public record BookingCancelled(Long bookingId, Long userId, String email, String reason, Long paymentId,
                                   boolean refundNeeded, String zoneName, String gameTitle, String startTime) {
    }
}
