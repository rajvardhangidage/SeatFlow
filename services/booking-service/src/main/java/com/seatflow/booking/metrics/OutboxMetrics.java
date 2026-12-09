package com.seatflow.booking.metrics;

import com.seatflow.booking.messaging.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * How far behind the outbox is. In Prometheus:
 * seatflow_outbox_pending (events saved but not yet sent to Kafka) and
 * seatflow_outbox_oldest_pending_seconds (how long the oldest of them has waited; 0 when none).
 * Normally both are near 0. If Kafka is down they grow, and nothing is lost: the events wait.
 *
 * <p>Read on each Prometheus scrape (every 15 s) with an indexed query. If the database cannot be
 * asked, the value is NaN (no data) instead of an error that would break the whole scrape.
 */
@Component
public class OutboxMetrics implements MeterBinder {

    private final OutboxEventRepository outbox;
    private final Clock clock;

    public OutboxMetrics(OutboxEventRepository outbox, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("seatflow.outbox.pending", this, OutboxMetrics::pending)
                .description("Events saved but not yet sent to Kafka").register(registry);
        Gauge.builder("seatflow.outbox.oldest.pending", this, OutboxMetrics::oldestPendingSeconds)
                .baseUnit("seconds").description("Age of the oldest event not yet sent to Kafka").register(registry);
    }

    double pending() {
        try {
            return outbox.countByPublishedAtIsNull();
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }

    double oldestPendingSeconds() {
        try {
            return outbox.findFirstByPublishedAtIsNullOrderByIdAsc()
                    .map(e -> Duration.between(e.getCreatedAt(), clock.instant()).toMillis() / 1000.0)
                    .orElse(0.0);
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}
