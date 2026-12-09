package com.seatflow.gateway.ratelimit;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The Redis-backed buckets. The filter itself is created in SecurityConfig and placed after
 * authorization; it is deliberately not a bean, or Spring Boot would also run it a second time as a
 * plain servlet filter.
 */
@Configuration
public class RateLimitConfig {

    @Bean
    RedisBuckets redisBuckets(RateLimitProperties properties) {
        return new RedisBuckets(properties.redis(), Clock.systemUTC());
    }
}
