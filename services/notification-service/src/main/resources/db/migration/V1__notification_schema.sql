-- notification-service owns notification_db. booking_id is a plain number (no foreign key across services).
CREATE TABLE notification_log (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    event_id   VARCHAR(64)  NOT NULL,
    booking_id BIGINT       NOT NULL,
    kind       VARCHAR(32)  NOT NULL,
    recipient  VARCHAR(255) NULL,
    subject    VARCHAR(255) NOT NULL,
    status     VARCHAR(16)  NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_notification_event UNIQUE (event_id),
    CONSTRAINT ck_notification_status CHECK (status IN ('SENT', 'SKIPPED')),
    INDEX idx_notification_booking (booking_id)
) ENGINE = InnoDB;

-- Events already handled, so a message delivered twice sends one email.
CREATE TABLE processed_events (
    event_id     VARCHAR(64)  NOT NULL,
    topic        VARCHAR(100) NOT NULL,
    processed_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (event_id)
) ENGINE = InnoDB;
