package com.seatflow.notification.messaging;

import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Have I seen this event before?" Kafka delivers at least once, so a message can arrive twice.
 * The id is saved in the same transaction as the work, so either both happen or neither does.
 */
@Component
public class EventDeduplicator {

    private final ProcessedEventRepository processed;
    private final Clock clock;

    public EventDeduplicator(ProcessedEventRepository processed, Clock clock) {
        this.processed = processed;
        this.clock = clock;
    }

    /** Returns true the first time an event id is seen (and remembers it), false for a repeat. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstTime(String eventId, String topic) {
        if (processed.existsById(eventId)) {
            return false;
        }
        processed.save(new ProcessedEvent(eventId, topic, clock.instant()));
        return true;
    }
}
