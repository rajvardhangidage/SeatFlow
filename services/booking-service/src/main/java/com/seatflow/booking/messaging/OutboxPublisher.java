package com.seatflow.booking.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends saved events to Kafka, oldest first, and marks each one sent only after Kafka confirmed it.
 * If Kafka is down the events simply wait. If we crash between "sent" and "marked", the event goes
 * out twice, which is fine because every consumer ignores an event id it has already seen.
 */
@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final OutboxTracing tracing;

    public OutboxPublisher(OutboxEventRepository outbox, KafkaTemplate<String, String> kafka, Clock clock,
                           PlatformTransactionManager txManager, OutboxTracing tracing) {
        this.tracing = tracing;
        this.outbox = outbox;
        this.kafka = kafka;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    @Scheduled(fixedDelayString = "${outbox.interval-ms:500}")
    public void publishPending() {
        publishBatch();
    }

    /** Returns how many events were sent. Stops at the first failure so order is kept. */
    public int publishBatch() {
        List<OutboxEvent> batch = outbox.findTop100ByPublishedAtIsNullOrderByIdAsc();
        int sent = 0;
        for (OutboxEvent event : batch) {
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(event.getTopic(), event.getKey(),
                        event.getPayload());
                record.headers().add(EventHeaders.EVENT_ID, event.getEventId().getBytes(StandardCharsets.UTF_8));
                // Continue the trace the event was saved in (see OutboxTracing).
                tracing.callInTraceOf(event.getTraceParent(), () -> kafka.send(record).get(5, TimeUnit.SECONDS));
                Long id = event.getId();
                tx.executeWithoutResult(s -> outbox.findById(id).ifPresent(e -> e.markPublished(clock.instant())));
                sent++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return sent;
            } catch (Exception e) {
                log.warn("Could not send event {} to {}; will retry: {}", event.getEventId(), event.getTopic(),
                        e.toString());
                return sent;
            }
        }
        return sent;
    }
}
