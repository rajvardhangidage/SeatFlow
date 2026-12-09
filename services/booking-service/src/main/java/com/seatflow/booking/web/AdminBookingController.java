package com.seatflow.booking.web;

import com.seatflow.booking.domain.BookingStatus;
import com.seatflow.booking.service.BookingService;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** SecurityConfig requires the ADMIN role for everything under /admin. */
@RestController
@RequestMapping("/api/booking/admin")
@Tag(name = "Admin", description = "View all bookings (ADMIN role)")
@SecurityRequirement(name = "bearerAuth")
public class AdminBookingController {

    private final BookingService bookings;

    public AdminBookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @GetMapping("/bookings")
    @Operation(summary = "All bookings, newest first, optionally filtered by status")
    public PageDto<BookingDto> all(@RequestParam(required = false) BookingStatus status,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") int size) {
        return bookings.listAll(status, page, size);
    }

    @PostMapping("/bookings/{id}/retry-refund")
    @Operation(summary = "Retry a refund that failed earlier")
    public BookingDto retryRefund(@PathVariable Long id) {
        return bookings.retryRefund(id);
    }
}
