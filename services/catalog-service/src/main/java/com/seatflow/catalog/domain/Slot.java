package com.seatflow.catalog.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One game on one device type in one zone for one hour, with a price per station tier. */
@Entity
@Table(name = "slots")
public class Slot {

    public static final Duration LENGTH = Duration.ofHours(1);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "zone_id", nullable = false)
    private Long zoneId;

    @Column(name = "game_id", nullable = false)
    private Long gameId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "device_type", nullable = false)
    private DeviceType deviceType;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false)
    private SlotStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Price per tier name (STANDARD, PREMIUM). */
    @ElementCollection
    @CollectionTable(name = "slot_prices", joinColumns = @JoinColumn(name = "slot_id"))
    @MapKeyColumn(name = "tier", length = 20)
    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    @BatchSize(size = 100)
    private Map<String, BigDecimal> prices = new HashMap<>();

    protected Slot() {
        // for JPA
    }

    public Slot(Long zoneId, Long gameId, DeviceType deviceType, Instant startTime, Map<String, BigDecimal> prices) {
        this.zoneId = zoneId;
        this.gameId = gameId;
        this.deviceType = deviceType;
        this.startTime = startTime;
        this.endTime = startTime.plus(LENGTH);
        this.status = SlotStatus.OPEN;
        this.createdAt = Instant.now();
        this.prices = new HashMap<>(prices);
    }

    public Long getId() {
        return id;
    }

    public Long getZoneId() {
        return zoneId;
    }

    public Long getGameId() {
        return gameId;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public Instant getEndTime() {
        return endTime;
    }

    public SlotStatus getStatus() {
        return status;
    }

    public Map<String, BigDecimal> getPrices() {
        return prices;
    }
}
