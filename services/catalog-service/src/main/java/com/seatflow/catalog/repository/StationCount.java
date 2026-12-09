package com.seatflow.catalog.repository;

import com.seatflow.catalog.domain.DeviceType;

/** How many active stations a zone has of one device type. */
public record StationCount(Long zoneId, DeviceType deviceType, long count) {
}
