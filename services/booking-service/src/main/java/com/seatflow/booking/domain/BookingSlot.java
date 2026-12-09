package com.seatflow.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Local copy of a catalog slot, saved the first time booking-service sees it. */
@Entity
@Table(name = "booking_slots")
public class BookingSlot {

    @Id
    @Column(name = "slot_id")
    private Long slotId;

    @Column(name = "zone_id", nullable = false)
    private Long zoneId;

    @Column(name = "zone_name", nullable = false)
    private String zoneName;

    @Column(name = "game_title", nullable = false)
    private String gameTitle;

    @Column(name = "device_type", nullable = false)
    private String deviceType;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BookingSlot() {
        // for JPA
    }

    public BookingSlot(Long slotId, Long zoneId, String zoneName, String gameTitle, String deviceType,
                       Instant startTime, Instant endTime) {
        this.slotId = slotId;
        this.zoneId = zoneId;
        this.zoneName = zoneName;
        this.gameTitle = gameTitle;
        this.deviceType = deviceType;
        this.startTime = startTime;
        this.endTime = endTime;
        this.createdAt = Instant.now();
    }

    public Long getSlotId() {
        return slotId;
    }

    public Long getZoneId() {
        return zoneId;
    }

    public String getZoneName() {
        return zoneName;
    }

    public String getGameTitle() {
        return gameTitle;
    }

    public String getDeviceType() {
        return deviceType;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public Instant getEndTime() {
        return endTime;
    }
}
