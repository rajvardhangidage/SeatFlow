-- payment-service owns payment_db. booking_id and user_id are plain numbers: they point at
-- another service's data, so there is deliberately no foreign key.
CREATE TABLE payments (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    booking_id      BIGINT        NOT NULL,
    user_id         BIGINT        NOT NULL,
    amount          DECIMAL(10,2) NOT NULL,
    method          VARCHAR(16)   NOT NULL,
    status          VARCHAR(16)   NOT NULL,
    failure_reason  VARCHAR(255)  NULL,
    idempotency_key VARCHAR(100)  NOT NULL,
    provider_ref    VARCHAR(40)   NOT NULL,
    created_at      DATETIME(6)   NOT NULL,
    updated_at      DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    -- the same charge request sent twice must produce one payment
    CONSTRAINT uq_payments_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_payments_amount CHECK (amount > 0),
    INDEX idx_payments_booking (booking_id),
    INDEX idx_payments_user (user_id, created_at)
) ENGINE=InnoDB;

CREATE TABLE refunds (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    payment_id BIGINT        NOT NULL,
    amount     DECIMAL(10,2) NOT NULL,
    reason     VARCHAR(100)  NOT NULL,
    status     VARCHAR(16)   NOT NULL,
    created_at DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    -- a payment is refunded at most once, so a repeated refund call cannot pay money back twice
    CONSTRAINT uq_refunds_payment UNIQUE (payment_id),
    CONSTRAINT fk_refunds_payment FOREIGN KEY (payment_id) REFERENCES payments (id)
) ENGINE=InnoDB;
