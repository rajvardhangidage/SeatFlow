package com.seatflow.catalog.web;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Tier;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Request and response bodies of the catalog API. Entities are never returned directly. */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    // ---- zones ----
    public record ZoneDto(Long id, String name, String city, String address, String description,
                          Map<String, Long> stationCounts) {
    }

    public record ZoneRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 255) String address,
            @Size(max = 1000) String description) {
    }

    // ---- stations ----
    public record StationDto(Long id, Long zoneId, String label, DeviceType deviceType, Tier tier,
                             String specs, int gridRow, int gridCol, String status) {
    }

    public record StationRequest(
            @NotBlank @Size(max = 40) String label,
            @NotNull DeviceType deviceType,
            @NotNull Tier tier,
            @Size(max = 255) String specs,
            @Min(1) int gridRow,
            @Min(1) int gridCol) {
    }

    /** Creates a rows x cols block of stations, labelled PREFIX-01, PREFIX-02 and so on. */
    public record BulkStationsRequest(
            @NotNull DeviceType deviceType,
            @NotNull Tier tier,
            @NotBlank @Size(max = 30) String labelPrefix,
            @Min(1) @Max(20) int rows,
            @Min(1) @Max(20) int cols,
            @Min(1) int startRow,
            @Size(max = 255) String specs) {
    }

    // ---- games ----
    public record GameDto(Long id, String title, String genre, DeviceType deviceType, String description) {
    }

    public record GameRequest(
            @NotBlank @Size(max = 120) String title,
            @NotBlank @Size(max = 60) String genre,
            @NotNull DeviceType deviceType,
            @Size(max = 1000) String description) {
    }

    // ---- slots ----
    public record SlotDto(Long id, Long zoneId, String zoneName, String city, Long gameId, String gameTitle,
                          String genre, DeviceType deviceType, Instant startTime, Instant endTime,
                          Map<String, BigDecimal> prices, long stationCount) {
    }

    /** Creates {@code count} back-to-back one-hour slots starting at firstStart. */
    public record GenerateSlotsRequest(
            @NotNull Long zoneId,
            @NotNull Long gameId,
            @NotNull Instant firstStart,
            @Min(1) @Max(24) int count,
            @NotEmpty Map<String, BigDecimal> prices) {
    }

    public record GenerateSlotsResult(int created, int skipped, List<Long> slotIds) {
    }

    // ---- internal (service to service) ----
    public record InternalStationDto(Long id, String label, Tier tier, int gridRow, int gridCol, BigDecimal price) {
    }

    public record InternalSlotDto(Long slotId, Long zoneId, String zoneName, Long gameId, String gameTitle,
                                  DeviceType deviceType, Instant startTime, Instant endTime, String status,
                                  List<InternalStationDto> stations) {
    }
}
