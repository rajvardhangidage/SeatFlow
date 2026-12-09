package com.seatflow.payment.messaging;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** An event waiting to be sent to Kafka. Saved in the same transaction as the change it describes. */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 36)
    private String eventId;

    @Column(nullable = false, length = 100)
    private String topic;

    @Column(name = "msg_key", nullable = false, length = 100)
    private String key;

    @Column(nullable = false, length = 4000)
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** W3C traceparent of the request or listener that saved this event; null if it was not traced. */
    @Column(name = "trace_parent", length = 55)
    private String traceParent;

    protected OutboxEvent() {
        // for JPA
    }

    public OutboxEvent(String eventId, String topic, String key, String payload, Instant createdAt) {
        this(eventId, topic, key, payload, createdAt, null);
    }

    public OutboxEvent(String eventId, String topic, String key, String payload, Instant createdAt,
                       String traceParent) {
        this.traceParent = traceParent;
        this.eventId = eventId;
        this.topic = topic;
        this.key = key;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    public void markPublished(Instant now) {
        this.publishedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public String getTopic() {
        return topic;
    }

    public String getKey() {
        return key;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getTraceParent() {
        return traceParent;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
