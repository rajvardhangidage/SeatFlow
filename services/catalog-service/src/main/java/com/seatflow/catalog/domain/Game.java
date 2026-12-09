package com.seatflow.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** What customers come to play. Each game runs on one device type. */
@Entity
@Table(name = "games")
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String genre;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "device_type", nullable = false)
    private DeviceType deviceType;

    @Column(nullable = false)
    private String description;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Game() {
        // for JPA
    }

    public Game(String title, String genre, DeviceType deviceType, String description) {
        update(title, genre, deviceType, description);
        this.createdAt = Instant.now();
    }

    public void update(String title, String genre, DeviceType deviceType, String description) {
        this.title = title.trim();
        this.genre = genre.trim();
        this.deviceType = deviceType;
        this.description = description == null ? "" : description.trim();
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getGenre() {
        return genre;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public String getDescription() {
        return description;
    }
}
