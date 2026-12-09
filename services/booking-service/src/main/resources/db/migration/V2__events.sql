-- Phase 3: events through Kafka.

-- A booking can now be waiting for the payment answer, and a refund can be pending.
ALTER TABLE bookings DROP CHECK ck_bookings_status;
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_status
    CHECK (status IN ('PENDING_PAYMENT', 'PAYMENT_PROCESSING', 'CONFIRMED', 'CANCELLED', 'EXPIRED'));
ALTER TABLE bookings DROP CHECK ck_bookings_refund;
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_refund
    CHECK (refund_status IN ('NONE', 'PENDING', 'REFUNDED', 'REFUND_FAILED'));

-- Taken from the login token when the hold is made, so notification-service can email the customer
-- without asking auth-service.
ALTER TABLE bookings ADD COLUMN contact_email VARCHAR(255) NULL;

-- Events waiting to be sent to Kafka. Written in the same transaction as the booking change.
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
