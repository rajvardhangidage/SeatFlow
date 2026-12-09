package com.seatflow.booking.domain;

public enum BookingStatus {
    PENDING_PAYMENT,
    /** Pay was pressed; waiting for payment-service to answer through Kafka. */
    PAYMENT_PROCESSING,
    CONFIRMED,
    CANCELLED,
    EXPIRED
}
