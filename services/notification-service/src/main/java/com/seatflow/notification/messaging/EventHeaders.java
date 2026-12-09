package com.seatflow.notification.messaging;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

public final class EventHeaders {

    public static final String EVENT_ID = "event-id";

    private EventHeaders() {
    }

    /** The unique id of the event, used to ignore a message that is delivered twice. */
    public static String eventId(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(EVENT_ID);
        if (header == null) {
            // Not retryable: waiting will not add a header. It goes straight to the dead-letter topic.
            throw new IllegalArgumentException("Record on " + record.topic() + " has no " + EVENT_ID + " header");
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
