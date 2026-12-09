package com.seatflow.booking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Business rules and client settings from application.yml. */
@ConfigurationProperties(prefix = "booking")
public record BookingProperties(
        @DefaultValue("10") int holdMinutes,
        @DefaultValue("10") int maxStationsPerHold,
        @DefaultValue("2") int cancellationCutoffHours,
        @DefaultValue Expiry expiry,
        @DefaultValue("120") int paymentProcessingSeconds,
        /* payment-service must not start a charge later than this many seconds before the hold ends. */
        @DefaultValue("30") int paymentDeadlineMarginSeconds) {

    public record Expiry(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("30000") long intervalMs,
            @DefaultValue("100") int batchSize) {
    }
}
