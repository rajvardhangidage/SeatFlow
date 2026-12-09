package com.seatflow.booking.web;

import com.seatflow.booking.service.BookingService;
import com.seatflow.booking.service.SlotInventoryService;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.HoldRequest;
import com.seatflow.booking.web.BookingDtos.PayRequest;
import com.seatflow.booking.web.BookingDtos.SlotAvailabilityDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/booking")
@Tag(name = "Booking", description = "Availability, holds, payment and cancellation")
public class BookingController {

    private final BookingService bookings;
    private final SlotInventoryService inventory;

    public BookingController(BookingService bookings, SlotInventoryService inventory) {
        this.bookings = bookings;
        this.inventory = inventory;
    }

    @GetMapping("/slots/{slotId}/stations")
    @Operation(summary = "Floor plan of a slot: every station with its price and state (public)")
    public SlotAvailabilityDto availability(@PathVariable Long slotId) {
        return inventory.availability(slotId);
    }

    @PostMapping("/holds")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Hold stations for 10 minutes and create a PENDING_PAYMENT booking",
            security = @SecurityRequirement(name = "bearerAuth"))
    public BookingDto hold(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody HoldRequest request) {
        return bookings.createHold(userId(jwt), jwt.getClaimAsString("email"), request);
    }

    @GetMapping("/bookings")
    @Operation(summary = "My bookings, newest first", security = @SecurityRequirement(name = "bearerAuth"))
    public List<BookingDto> mine(@AuthenticationPrincipal Jwt jwt) {
        return bookings.listMine(userId(jwt));
    }

    @GetMapping("/bookings/{id}")
    @Operation(summary = "One of my bookings", security = @SecurityRequirement(name = "bearerAuth"))
    public BookingDto one(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return bookings.getMine(userId(jwt), id);
    }

    @PostMapping("/bookings/{id}/pay")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Start paying for a pending booking (mock payment provider). Returns 202 with the booking "
            + "in PAYMENT_PROCESSING; poll GET /bookings/{id} until it is CONFIRMED or CANCELLED.",
            security = @SecurityRequirement(name = "bearerAuth"))
    public BookingDto pay(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                          @Parameter(description = "Send a fresh random value per payment attempt. "
                                  + "Repeating the same value never charges twice.")
                          @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                          @Valid @RequestBody PayRequest request) {
        return bookings.pay(userId(jwt), id, request, idempotencyKey);
    }

    @PostMapping("/bookings/{id}/cancel")
    @Operation(summary = "Cancel a booking: releases a hold, or refunds a confirmed booking",
            security = @SecurityRequirement(name = "bearerAuth"))
    public BookingDto cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return bookings.cancel(userId(jwt), id);
    }

    /** The user id comes from the verified token, never from the request. */
    static Long userId(Jwt jwt) {
        return Long.valueOf(jwt.getSubject());
    }
}
