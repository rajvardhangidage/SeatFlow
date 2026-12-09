-- Events: the outbox (what we still have to tell Kafka) and the ids of events already handled.
CREATE TABLE outbox_events (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    event_id     VARCHAR(36)   NOT NULL,
    topic        VARCHAR(100)  NOT NULL,
    msg_key      VARCHAR(100)  NOT NULL,
    payload      VARCHAR(4000) NOT NULL,
    created_at   DATETIME(6)   NOT NULL,
    published_at DATETIME(6)   NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_outbox_event_id UNIQUE (event_id),
    INDEX idx_outbox_unpublished (published_at, id)
) ENGINE = InnoDB;

-- Events already handled, so a message delivered twice is only acted on once.
CREATE TABLE processed_events (
    event_id     VARCHAR(64)  NOT NULL,
    topic        VARCHAR(100) NOT NULL,
    processed_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (event_id)
) ENGINE = InnoDB;
