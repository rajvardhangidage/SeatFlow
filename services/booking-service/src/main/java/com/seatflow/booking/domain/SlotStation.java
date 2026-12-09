package com.seatflow.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One station in one slot: the thing that must never be sold twice. Rows are changed only after
 * taking a row lock (see SlotStationRepository), always in station id order.
 */
@Entity
@Table(name = "slot_stations")
public class SlotStation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "slot_id", nullable = false)
    private Long slotId;

    @Column(name = "station_id", nullable = false)
    private Long stationId;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private String tier;

    @Column(name = "grid_row", nullable = false)
    private int gridRow;

    @Column(name = "grid_col", nullable = false)
    private int gridCol;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false)
    private StationState status;

    @Column(name = "booking_id")
    private Long bookingId;

    @Column(name = "hold_expires_at")
    private Instant holdExpiresAt;

    protected SlotStation() {
        // for JPA
    }

    public SlotStation(Long slotId, Long stationId, String label, String tier, int gridRow, int gridCol,
                       BigDecimal price) {
        this.slotId = slotId;
        this.stationId = stationId;
        this.label = label;
        this.tier = tier;
        this.gridRow = gridRow;
        this.gridCol = gridCol;
        this.price = price;
        this.status = StationState.AVAILABLE;
    }

    /** Free to take: never held, or held by someone whose hold has run out. */
    public boolean isTakeableAt(Instant now) {
        return status == StationState.AVAILABLE
                || (status == StationState.HELD && holdExpiresAt != null && !holdExpiresAt.isAfter(now));
    }

    /** What a customer should see: a stale hold counts as available. */
    public StationState visibleStateAt(Instant now) {
        return isTakeableAt(now) ? StationState.AVAILABLE : status;
    }

    public void hold(Long bookingId, Instant expiresAt) {
        this.status = StationState.HELD;
        this.bookingId = bookingId;
        this.holdExpiresAt = expiresAt;
    }

    public void book() {
        this.status = StationState.BOOKED;
        this.holdExpiresAt = null;
    }

    public void release() {
        this.status = StationState.AVAILABLE;
        this.bookingId = null;
        this.holdExpiresAt = null;
    }

    public Long getId() {
        return id;
    }

    public Long getSlotId() {
        return slotId;
    }

    public Long getStationId() {
        return stationId;
    }

    public String getLabel() {
        return label;
    }

    public String getTier() {
        return tier;
    }

    public int getGridRow() {
        return gridRow;
    }

    public int getGridCol() {
        return gridCol;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public StationState getStatus() {
        return status;
    }

    public Long getBookingId() {
        return bookingId;
    }

    public Instant getHoldExpiresAt() {
        return holdExpiresAt;
    }
}
