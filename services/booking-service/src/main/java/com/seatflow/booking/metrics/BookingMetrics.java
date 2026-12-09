package com.seatflow.booking.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Business counters for the dashboard. In Prometheus:
 * seatflow_bookings_held_total and seatflow_bookings_finished_total{outcome="confirmed|expired|cancelled|payment_failed"}.
 *
 * <p>Labels only ever take these fixed values (never a booking or user id), so the number of series
 * stays tiny. Counts are added only after the transaction commits: a change that is rolled back
 * did not happen and must not be counted.
 */
@Component
public class BookingMetrics {

    public enum Outcome { CONFIRMED, EXPIRED, CANCELLED, PAYMENT_FAILED }

    private final Counter created;
    private final Map<Outcome, Counter> finished = new EnumMap<>(Outcome.class);

    public BookingMetrics(MeterRegistry registry) {
        // Not "...created": Prometheus reserves the _created suffix and would quietly rename the metric.
        created = Counter.builder("seatflow.bookings.held")
                .description("Holds created (a booking starts as a hold)").register(registry);
        for (Outcome outcome : Outcome.values()) {   // registered up front, so every line starts at 0
            finished.put(outcome, Counter.builder("seatflow.bookings.finished")
                    .description("Bookings that reached a final state")
                    .tag("outcome", outcome.name().toLowerCase(Locale.ROOT)).register(registry));
        }
    }

    public void holdCreated() {
        afterCommit(created::increment);
    }

    public void finished(Outcome outcome) {
        afterCommit(finished.get(outcome)::increment);
    }

    static void afterCommit(Runnable count) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    count.run();
                }
            });
        } else {
            count.run();
        }
    }
}
