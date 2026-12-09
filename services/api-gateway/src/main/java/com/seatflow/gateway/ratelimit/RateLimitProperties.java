package com.seatflow.gateway.ratelimit;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Rate limits, from application.yml (gateway.rate-limits). Each rule says: requests matching this
 * method and path may happen {@code capacity} times per {@code period}, counted per client IP or per
 * logged-in user.
 */
@ConfigurationProperties(prefix = "gateway.rate-limits")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue Redis redis,
        @DefaultValue List<Rule> rules) {

    public record Redis(
            @DefaultValue("localhost") String host,
            @DefaultValue("6379") int port,
            /* How long one Redis call may take before we give up and let the request through. */
            @DefaultValue("250ms") Duration timeout,
            /* After a Redis failure, how long to skip Redis (and let everything through) before trying again. */
            @DefaultValue("5s") Duration retryAfterFailure) {
    }

    public enum CountBy { IP, USER }

    public record Rule(String name, String method, String path, CountBy countBy, long capacity, Duration period) {
    }
}
