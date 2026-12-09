package com.seatflow.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One bookable machine (a PC, a console, a VR rig or an arcade cabinet) at a fixed spot on the zone floor. */
@Entity
@Table(name = "stations")
public class Station {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "zone_id", nullable = false)
    private Long zoneId;

    @Column(nullable = false)
    private String label;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "device_type", nullable = false)
    private DeviceType deviceType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false)
    private Tier tier;

    @Column(nullable = false)
    private String specs;

    @Column(name = "grid_row", nullable = false)
    private int gridRow;

    @Column(name = "grid_col", nullable = false)
    private int gridCol;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false)
    private StationStatus status;

    protected Station() {
        // for JPA
    }

    public Station(Long zoneId, String label, DeviceType deviceType, Tier tier, String specs,
                   int gridRow, int gridCol) {
        this.zoneId = zoneId;
        this.status = StationStatus.ACTIVE;
        update(label, deviceType, tier, specs, gridRow, gridCol);
    }

    public void update(String label, DeviceType deviceType, Tier tier, String specs, int gridRow, int gridCol) {
        this.label = label.trim();
        this.deviceType = deviceType;
        this.tier = tier;
        this.specs = specs == null ? "" : specs.trim();
        this.gridRow = gridRow;
        this.gridCol = gridCol;
    }

    /** Stations are switched off, not deleted, so old bookings keep making sense. */
    public void deactivate() {
        this.status = StationStatus.INACTIVE;
    }

    public Long getId() {
        return id;
    }

    public Long getZoneId() {
        return zoneId;
    }

    public String getLabel() {
        return label;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public Tier getTier() {
        return tier;
    }

    public String getSpecs() {
        return specs;
    }

    public int getGridRow() {
        return gridRow;
    }

    public int getGridCol() {
        return gridCol;
    }

    public StationStatus getStatus() {
        return status;
    }
}
