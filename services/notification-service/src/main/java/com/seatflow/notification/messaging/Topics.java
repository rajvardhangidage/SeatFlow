package com.seatflow.notification.messaging;

import java.util.List;

/** Every Kafka topic in the system. One event, one topic. The key is always the booking id, so one booking's events stay in order. */
public final class Topics {

    public static final String PAYMENT_REQUESTED = "payment.requested";
    public static final String PAYMENT_SUCCEEDED = "payment.succeeded";
    public static final String PAYMENT_FAILED = "payment.failed";
    public static final String PAYMENT_REFUNDED = "payment.refunded";
    public static final String PAYMENT_REFUND_FAILED = "payment.refund-failed";
    public static final String BOOKING_CONFIRMED = "booking.confirmed";
    public static final String BOOKING_CANCELLED = "booking.cancelled";

    public static final List<String> ALL = List.of(PAYMENT_REQUESTED, PAYMENT_SUCCEEDED, PAYMENT_FAILED,
            PAYMENT_REFUNDED, PAYMENT_REFUND_FAILED, BOOKING_CONFIRMED, BOOKING_CANCELLED);

    private Topics() {
    }
}
