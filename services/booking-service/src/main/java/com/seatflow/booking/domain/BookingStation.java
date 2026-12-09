package com.seatflow.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** A station inside a booking, with the label and price as they were when the booking was made. */
@Entity
@Table(name = "booking_stations")
public class BookingStation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false)
    private Long bookingId;

    @Column(name = "station_id", nullable = false)
    private Long stationId;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private String tier;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    protected BookingStation() {
        // for JPA
    }

    public BookingStation(Long bookingId, Long stationId, String label, String tier, BigDecimal price) {
        this.bookingId = bookingId;
        this.stationId = stationId;
        this.label = label;
        this.tier = tier;
        this.price = price;
    }

    public Long getBookingId() {
        return bookingId;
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

    public BigDecimal getPrice() {
        return price;
    }
}
