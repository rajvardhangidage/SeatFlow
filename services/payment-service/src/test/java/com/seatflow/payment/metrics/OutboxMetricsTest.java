package com.seatflow.payment.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seatflow.payment.messaging.OutboxEvent;
import com.seatflow.payment.messaging.OutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class OutboxMetricsTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");

    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        new OutboxMetrics(outbox, Clock.fixed(NOW, ZoneOffset.UTC)).bindTo(meters);
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    @Test
    void reportsHowManyEventsWaitAndHowLongTheOldestHasWaited() {
        when(outbox.countByPublishedAtIsNull()).thenReturn(3L);
        when(outbox.findFirstByPublishedAtIsNullOrderByIdAsc()).thenReturn(Optional.of(
                new OutboxEvent("e1", "t", "1", "{}", NOW.minusSeconds(42))));

        assertThat(gauge("seatflow.outbox.pending")).isEqualTo(3);
        assertThat(gauge("seatflow.outbox.oldest.pending")).isEqualTo(42);
    }

    @Test
    void anEmptyOutboxIsZero() {
        when(outbox.countByPublishedAtIsNull()).thenReturn(0L);
        when(outbox.findFirstByPublishedAtIsNullOrderByIdAsc()).thenReturn(Optional.empty());

        assertThat(gauge("seatflow.outbox.pending")).isZero();
        assertThat(gauge("seatflow.outbox.oldest.pending")).isZero();
    }

    @Test
    void aDatabaseOutageGivesNoDataInsteadOfBreakingTheScrape() {
        when(outbox.countByPublishedAtIsNull()).thenThrow(new DataAccessResourceFailureException("db down"));
        when(outbox.findFirstByPublishedAtIsNullOrderByIdAsc()).thenThrow(new DataAccessResourceFailureException("db down"));

        assertThat(gauge("seatflow.outbox.pending")).isNaN();
        assertThat(gauge("seatflow.outbox.oldest.pending")).isNaN();
    }
}
