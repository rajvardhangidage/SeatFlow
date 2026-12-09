package com.seatflow.booking.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Request and response bodies of the booking API. Entities are never returned directly. */
public final class BookingDtos {

    private BookingDtos() {
    }

    // ---- availability ----
    public record StationAvailabilityDto(Long stationId, String label, String tier, int gridRow, int gridCol,
                                         BigDecimal price,
                                         @Schema(description = "AVAILABLE, HELD or BOOKED") String state) {
    }

    public record SlotAvailabilityDto(Long slotId, Long zoneId, String zoneName, String gameTitle,
                                      String deviceType, Instant startTime, Instant endTime,
                                      List<StationAvailabilityDto> stations) {
    }

    // ---- requests ----
    public record HoldRequest(
            @NotNull Long slotId,
            @NotEmpty @Size(max = 50) List<@NotNull Long> stationIds) {
    }

    public record PayRequest(
            @NotBlank @Pattern(regexp = "CARD|UPI|WALLET") @Schema(example = "CARD") String method,
            @Pattern(regexp = "SUCCESS|FAIL")
            @Schema(description = "Demo only: force the mock provider to succeed or fail", example = "SUCCESS")
            String simulate) {
    }

    // ---- responses ----
    public record SlotInfo(Long slotId, Long zoneId, String zoneName, String gameTitle, String deviceType,
                           Instant startTime, Instant endTime) {
    }

    public record BookingStationDto(Long stationId, String label, String tier, BigDecimal price) {
    }

    public record BookingDto(Long id, Long userId, String status, SlotInfo slot, List<BookingStationDto> stations,
                             BigDecimal totalAmount, Instant holdExpiresAt, String ticketCode,
                             String refundStatus, String cancelReason, Instant createdAt) {
    }

    public record PageDto<T>(List<T> items, long total, int page, int size) {
    }
}
