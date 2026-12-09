package com.seatflow.booking.domain;

public enum RefundStatus {
    NONE,
    /** A refund was asked for; payment-service has not answered yet. */
    PENDING,
    REFUNDED,
    /** The refund failed; an admin can retry it. */
    REFUND_FAILED
}
