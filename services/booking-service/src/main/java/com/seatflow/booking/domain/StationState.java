package com.seatflow.booking.domain;

/** AVAILABLE -> HELD -> BOOKED. An expired or cancelled hold goes back to AVAILABLE. */
public enum StationState {
    AVAILABLE,
    HELD,
    BOOKED
}
