-- booking_db: availability of every station in every slot, holds and bookings.
--
-- THE RULE: a station in a slot is sold to at most one booking. It is protected twice:
--   1. slot_stations has exactly one row per (slot, station) (unique key), and every hold or
--      confirmation takes a row lock (SELECT ... FOR UPDATE) on those rows before changing them;
--   2. a row points at the single booking that currently owns it (booking_id).
-- Ids of slots and stations come from catalog-service; there are no foreign keys across schemas.

-- Local copy of what we need to know about a slot, filled the first time the slot is seen.
CREATE TABLE booking_slots (
    slot_id     BIGINT       NOT NULL,
    zone_id     BIGINT       NOT NULL,
    zone_name   VARCHAR(120) NOT NULL,
    game_title  VARCHAR(120) NOT NULL,
    device_type VARCHAR(20)  NOT NULL,
    start_time  DATETIME(6)  NOT NULL,
    end_time    DATETIME(6)  NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (slot_id),
    INDEX idx_booking_slots_start (start_time)
) ENGINE = InnoDB;

CREATE TABLE bookings (
    id               BIGINT         NOT NULL AUTO_INCREMENT,
    user_id          BIGINT         NOT NULL,
    slot_id          BIGINT         NOT NULL,
    status           VARCHAR(20)    NOT NULL,
    total_amount     DECIMAL(10, 2) NOT NULL,
    hold_expires_at  DATETIME(6)    NOT NULL,
    ticket_code      VARCHAR(20)    NULL,
    payment_id       BIGINT         NULL,
    payment_attempts INT            NOT NULL,
    refund_status    VARCHAR(20)    NOT NULL,
    cancel_reason    VARCHAR(40)    NULL,
    -- "userId:slotId" while PENDING_PAYMENT, NULL afterwards. The unique key below makes
    -- "one active hold per user per slot" a database rule, not just an if-statement.
    active_hold_key  VARCHAR(60)    NULL,
    created_at       DATETIME(6)    NOT NULL,
    updated_at       DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_bookings_ticket UNIQUE (ticket_code),
    CONSTRAINT uq_bookings_active_hold UNIQUE (active_hold_key),
    CONSTRAINT fk_bookings_slot FOREIGN KEY (slot_id) REFERENCES booking_slots (slot_id),
    CONSTRAINT ck_bookings_status CHECK (status IN ('PENDING_PAYMENT', 'CONFIRMED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT ck_bookings_refund CHECK (refund_status IN ('NONE', 'REFUNDED', 'REFUND_FAILED')),
    INDEX idx_bookings_user (user_id, created_at),
    INDEX idx_bookings_due (status, hold_expires_at)
) ENGINE = InnoDB;

CREATE TABLE slot_stations (
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    slot_id         BIGINT         NOT NULL,
    station_id      BIGINT         NOT NULL,
    label           VARCHAR(40)    NOT NULL,
    tier            VARCHAR(20)    NOT NULL,
    grid_row        INT            NOT NULL,
    grid_col        INT            NOT NULL,
    price           DECIMAL(10, 2) NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    booking_id      BIGINT         NULL,
    hold_expires_at DATETIME(6)    NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_slot_stations UNIQUE (slot_id, station_id),
    CONSTRAINT fk_slot_stations_slot FOREIGN KEY (slot_id) REFERENCES booking_slots (slot_id),
    CONSTRAINT fk_slot_stations_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT ck_slot_stations_status CHECK (status IN ('AVAILABLE', 'HELD', 'BOOKED')),
    -- an AVAILABLE station belongs to nobody; a HELD or BOOKED one always has an owner
    CONSTRAINT ck_slot_stations_owner CHECK (
        (status = 'AVAILABLE' AND booking_id IS NULL) OR (status <> 'AVAILABLE' AND booking_id IS NOT NULL)),
    INDEX idx_slot_stations_booking (booking_id)
) ENGINE = InnoDB;

-- What a booking contains (a snapshot, so history stays right after a station is changed or released).
CREATE TABLE booking_stations (
    id         BIGINT         NOT NULL AUTO_INCREMENT,
    booking_id BIGINT         NOT NULL,
    station_id BIGINT         NOT NULL,
    label      VARCHAR(40)    NOT NULL,
    tier       VARCHAR(20)    NOT NULL,
    price      DECIMAL(10, 2) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_booking_stations UNIQUE (booking_id, station_id),
    CONSTRAINT fk_booking_stations_booking FOREIGN KEY (booking_id) REFERENCES bookings (id)
) ENGINE = InnoDB;
