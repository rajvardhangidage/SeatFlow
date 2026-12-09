package com.seatflow.booking.messaging;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only way a service announces something. The event is saved in the database, in the SAME
 * transaction as the change, and OutboxPublisher sends it to Kafka afterwards. So an event is never
 * lost when Kafka is down, and never sent for a change that was rolled back.
 */
@Component
public class OutboxService {

    private final OutboxEventRepository outbox;
    private final Clock clock;
    private final OutboxTracing tracing;

    public OutboxService(OutboxEventRepository outbox, Clock clock, OutboxTracing tracing) {
        this.outbox = outbox;
        this.clock = clock;
        this.tracing = tracing;
    }

    /** MANDATORY: calling this outside a transaction is a bug and fails loudly. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(String topic, Object bookingKey, Object payload) {
        outbox.save(new OutboxEvent(UUID.randomUUID().toString(), topic, String.valueOf(bookingKey),
                Json.write(payload), clock.instant(), tracing.currentTraceParent()));
    }
}
