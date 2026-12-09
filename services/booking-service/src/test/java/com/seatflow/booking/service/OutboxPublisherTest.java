package com.seatflow.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seatflow.booking.messaging.OutboxEvent;
import com.seatflow.booking.messaging.OutboxEventRepository;
import com.seatflow.booking.messaging.OutboxPublisher;
import com.seatflow.booking.messaging.OutboxTracing;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;

/** What the outbox sender does when Kafka is down, and when it comes back. */
class OutboxPublisherTest {

    private OutboxEventRepository repo;
    private KafkaTemplate<String, String> kafka;
    private OutboxPublisher publisher;
    private OutboxEvent first;
    private OutboxEvent second;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        repo = mock(OutboxEventRepository.class);
        kafka = mock(KafkaTemplate.class);
        publisher = new OutboxPublisher(repo, kafka, new MutableClock(Instant.parse("2026-12-10T10:00:00Z")),
                mock(PlatformTransactionManager.class), OutboxTracing.off());
        first = new OutboxEvent("e1", "booking.confirmed", "1", "{}", Instant.now());
        second = new OutboxEvent("e2", "booking.confirmed", "2", "{}", Instant.now());
        org.springframework.test.util.ReflectionTestUtils.setField(first, "id", 1L);
        org.springframework.test.util.ReflectionTestUtils.setField(second, "id", 2L);
        when(repo.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(first, second));
        when(repo.findById(1L)).thenReturn(Optional.of(first));
        when(repo.findById(2L)).thenReturn(Optional.of(second));
    }

    @Test
    void whenKafkaIsDownNothingIsMarkedSentSoTheEventsWait() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        int sent = publisher.publishBatch();

        assertThat(sent).isZero();
        assertThat(first.getPublishedAt()).isNull();
        assertThat(second.getPublishedAt()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void whenKafkaIsBackEverythingIsSentInOrderAndMarked() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        int sent = publisher.publishBatch();

        assertThat(sent).isEqualTo(2);
        assertThat(first.getPublishedAt()).isNotNull();
        assertThat(second.getPublishedAt()).isNotNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailureStopsTheBatchSoLaterEventsNeverOvertakeEarlierOnes() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        int sent = publisher.publishBatch();

        assertThat(sent).isEqualTo(1);
        assertThat(first.getPublishedAt()).isNotNull();
        assertThat(second.getPublishedAt()).isNull();
    }
}
