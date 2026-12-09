package com.seatflow.booking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Where the other services live and how long we wait for them. */
@ConfigurationProperties(prefix = "clients")
public record ClientProperties(@DefaultValue Target catalog) {

    public record Target(
            @DefaultValue("http://localhost") String baseUrl,
            @DefaultValue("2000") int connectTimeoutMs,
            @DefaultValue("3000") int readTimeoutMs,
            @DefaultValue Breaker circuitBreaker) {
    }

    /**
     * When to stop calling a failing service for a while. With the defaults: once at least 5 of the
     * last 10 calls were made and half of them failed, calls fail at once for 30 s; then 2 trial calls
     * decide whether to close again (both fine) or stay open (still failing).
     */
    public record Breaker(
            @DefaultValue("10") int windowSize,
            @DefaultValue("5") int minimumCalls,
            @DefaultValue("50") int failureRatePercent,
            @DefaultValue("30") int openSeconds,
            @DefaultValue("2") int halfOpenCalls) {
    }
}
