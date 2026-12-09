package com.seatflow.gateway.ratelimit;

import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

/**
 * The token buckets, stored in Redis so that every gateway instance counts together.
 *
 * <p>Redis is allowed to be down. Then {@link #tryConsume} returns empty and the caller lets the
 * request through ("fail open"): a cache outage must not stop people from logging in. To keep that
 * cheap, after a failure Redis is skipped for a few seconds instead of every request waiting for
 * the timeout again. The connection is made lazily, so the gateway also starts without Redis.
 */
public class RedisBuckets implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(RedisBuckets.class);

    private final RedisClient client;
    private final Duration timeout;
    private final Duration retryAfterFailure;
    private final Clock clock;

    private volatile StatefulRedisConnection<String, byte[]> connection;
    private volatile ProxyManager<String> buckets;
    private volatile Instant skipRedisUntil = Instant.MIN;

    public RedisBuckets(RateLimitProperties.Redis redis, Clock clock) {
        this.timeout = redis.timeout();
        this.retryAfterFailure = redis.retryAfterFailure();
        this.clock = clock;
        this.client = RedisClient.create(RedisURI.builder()
                .withHost(redis.host()).withPort(redis.port()).withTimeout(redis.timeout()).build());
        this.client.setOptions(ClientOptions.builder()
                .socketOptions(SocketOptions.builder().connectTimeout(redis.timeout()).build())
                .timeoutOptions(TimeoutOptions.enabled(redis.timeout()))
                // While disconnected, fail commands at once instead of queueing them until the timeout.
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .build());
    }

    /**
     * Takes one token from the bucket with this key. Returns the result, or empty if Redis could not
     * be asked (in which case the caller should let the request through).
     */
    public Optional<ConsumptionProbe> tryConsume(String key, BucketConfiguration configuration) {
        if (clock.instant().isBefore(skipRedisUntil)) {
            return Optional.empty();
        }
        try {
            return Optional.of(buckets().builder().build(key, () -> configuration).tryConsumeAndReturnRemaining(1));
        } catch (RuntimeException e) {
            skipRedisUntil = clock.instant().plus(retryAfterFailure);
            log.warn("Rate limiting is off for {} because Redis is not answering ({}). Requests are let through.",
                    retryAfterFailure, e.toString());
            return Optional.empty();
        }
    }

    private ProxyManager<String> buckets() {
        ProxyManager<String> ready = buckets;
        if (ready != null) {
            return ready;
        }
        synchronized (this) {
            if (buckets == null) {
                connection = client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
                buckets = Bucket4jLettuce.casBasedBuilder(connection)
                        .requestTimeout(timeout)
                        // A bucket's key is removed from Redis once it would be full again anyway.
                        .expirationAfterWrite(ExpirationAfterWriteStrategy
                                .basedOnTimeForRefillingBucketUpToMax(Duration.ofSeconds(10)))
                        .build();
                log.info("Rate limiting connected to Redis");
            }
            return buckets;
        }
    }

    @Override
    public void destroy() {
        if (connection != null) {
            connection.close();
        }
        client.shutdown();
    }
}
