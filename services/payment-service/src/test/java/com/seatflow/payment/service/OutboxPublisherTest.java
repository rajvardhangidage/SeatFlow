package com.seatflow.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seatflow.payment.messaging.OutboxEvent;
import com.seatflow.payment.messaging.OutboxEventRepository;
import com.seatflow.payment.messaging.OutboxPublisher;
import com.seatflow.payment.messaging.OutboxTracing;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

class OutboxPublisherTest {

    private KafkaTemplate<String, String> kafka;
    private OutboxPublisher publisher;
    private OutboxEvent first;
    private OutboxEvent second;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        kafka = mock(KafkaTemplate.class);
        publisher = new OutboxPublisher(repo, kafka, Clock.fixed(Instant.parse("2030-01-01T10:00:00Z"), ZoneOffset.UTC),
                mock(PlatformTransactionManager.class), OutboxTracing.off());
        first = new OutboxEvent("e1", "payment.succeeded", "1", "{}", Instant.now());
        second = new OutboxEvent("e2", "payment.succeeded", "2", "{}", Instant.now());
        ReflectionTestUtils.setField(first, "id", 1L);
        ReflectionTestUtils.setField(second, "id", 2L);
        when(repo.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(first, second));
        when(repo.findById(1L)).thenReturn(Optional.of(first));
        when(repo.findById(2L)).thenReturn(Optional.of(second));
    }

    @Test
    void whenKafkaIsDownNothingIsMarkedSent() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(new RuntimeException("down")));

        assertThat(publisher.publishBatch()).isZero();
        assertThat(first.getPublishedAt()).isNull();
        assertThat(second.getPublishedAt()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailureStopsTheBatchSoOrderIsKept() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("down")));

        assertThat(publisher.publishBatch()).isEqualTo(1);
        assertThat(first.getPublishedAt()).isNotNull();
        assertThat(second.getPublishedAt()).isNull();
    }
}
