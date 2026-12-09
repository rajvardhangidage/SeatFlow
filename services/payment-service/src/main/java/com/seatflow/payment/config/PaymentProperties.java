package com.seatflow.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "payment.mock")
public record PaymentProperties(boolean allowSimulation) {
}
