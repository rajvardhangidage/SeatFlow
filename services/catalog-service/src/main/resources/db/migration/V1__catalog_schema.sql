-- catalog_db: zones, stations, games, slots and slot prices.
--
-- A slot is "one game on one device type in one zone for one hour". Because a station has
-- exactly one device type, a station can appear in at most one slot at any moment as long as
-- slots of the same (zone, device type) never overlap. The service checks that; the unique key
-- below is the last line of defence for identical start times.

CREATE TABLE zones (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    name        VARCHAR(120)  NOT NULL,
    city        VARCHAR(80)   NOT NULL,
    address     VARCHAR(255)  NOT NULL,
    description VARCHAR(1000) NOT NULL,
    created_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_zones_name_city UNIQUE (name, city)
) ENGINE = InnoDB;

CREATE TABLE stations (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    zone_id     BIGINT       NOT NULL,
    label       VARCHAR(40)  NOT NULL,
    device_type VARCHAR(20)  NOT NULL,
    tier        VARCHAR(20)  NOT NULL,
    specs       VARCHAR(255) NOT NULL,
    grid_row    INT          NOT NULL,
    grid_col    INT          NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_stations_zone FOREIGN KEY (zone_id) REFERENCES zones (id),
    CONSTRAINT uq_stations_label UNIQUE (zone_id, label),
    CONSTRAINT uq_stations_position UNIQUE (zone_id, grid_row, grid_col),
    CONSTRAINT ck_stations_device CHECK (device_type IN ('PC', 'CONSOLE', 'VR', 'ARCADE')),
    CONSTRAINT ck_stations_tier CHECK (tier IN ('STANDARD', 'PREMIUM')),
    CONSTRAINT ck_stations_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_stations_grid CHECK (grid_row >= 1 AND grid_col >= 1)
) ENGINE = InnoDB;

CREATE TABLE games (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    title       VARCHAR(120)  NOT NULL,
    genre       VARCHAR(60)   NOT NULL,
    device_type VARCHAR(20)   NOT NULL,
    description VARCHAR(1000) NOT NULL,
    created_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_games_title UNIQUE (title),
    CONSTRAINT ck_games_device CHECK (device_type IN ('PC', 'CONSOLE', 'VR', 'ARCADE'))
) ENGINE = InnoDB;

CREATE TABLE slots (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    zone_id     BIGINT      NOT NULL,
    game_id     BIGINT      NOT NULL,
    device_type VARCHAR(20) NOT NULL,
    start_time  DATETIME(6) NOT NULL,
    end_time    DATETIME(6) NOT NULL,
    status      VARCHAR(20) NOT NULL,
    created_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_slots_zone FOREIGN KEY (zone_id) REFERENCES zones (id),
    CONSTRAINT fk_slots_game FOREIGN KEY (game_id) REFERENCES games (id),
    CONSTRAINT uq_slots_zone_device_start UNIQUE (zone_id, device_type, start_time),
    CONSTRAINT ck_slots_status CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_slots_time CHECK (end_time > start_time),
    INDEX idx_slots_start (start_time),
    INDEX idx_slots_game_start (game_id, start_time)
) ENGINE = InnoDB;

CREATE TABLE slot_prices (
    slot_id BIGINT         NOT NULL,
    tier    VARCHAR(20)    NOT NULL,
    price   DECIMAL(10, 2) NOT NULL,
    PRIMARY KEY (slot_id, tier),
    CONSTRAINT fk_slot_prices_slot FOREIGN KEY (slot_id) REFERENCES slots (id) ON DELETE CASCADE,
    CONSTRAINT ck_slot_prices_price CHECK (price >= 0)
) ENGINE = InnoDB;
