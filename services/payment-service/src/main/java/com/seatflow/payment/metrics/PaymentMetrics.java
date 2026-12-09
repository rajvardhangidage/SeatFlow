package com.seatflow.payment.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * seatflow_payments_total{outcome="succeeded|failed|too_late"}: what happened to each payment request.
 * too_late = picked up after the hold's pay-by deadline, so nothing was charged (phase 4).
 * Fixed label values only; counted after the transaction commits.
 */
@Component
public class PaymentMetrics {

    public enum Outcome { SUCCEEDED, FAILED, TOO_LATE }

    private final Map<Outcome, Counter> payments = new EnumMap<>(Outcome.class);

    public PaymentMetrics(MeterRegistry registry) {
        for (Outcome outcome : Outcome.values()) {
            payments.put(outcome, Counter.builder("seatflow.payments")
                    .description("Payment requests handled, by result")
                    .tag("outcome", outcome.name().toLowerCase(Locale.ROOT)).register(registry));
        }
    }

    public void record(Outcome outcome) {
        Counter counter = payments.get(outcome);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    counter.increment();
                }
            });
        } else {
            counter.increment();
        }
    }
}
