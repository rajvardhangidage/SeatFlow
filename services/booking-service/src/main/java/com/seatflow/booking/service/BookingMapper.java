package com.seatflow.booking.service;

import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingSlot;
import com.seatflow.booking.domain.BookingStation;
import com.seatflow.booking.repository.BookingSlotRepository;
import com.seatflow.booking.repository.BookingStationRepository;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.BookingStationDto;
import com.seatflow.booking.web.BookingDtos.SlotInfo;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Turns entities into response DTOs, loading related rows in bulk to avoid one query per booking. */
@Component
public class BookingMapper {

    private final BookingSlotRepository slots;
    private final BookingStationRepository bookingStations;

    public BookingMapper(BookingSlotRepository slots, BookingStationRepository bookingStations) {
        this.slots = slots;
        this.bookingStations = bookingStations;
    }

    public BookingDto toDto(Booking booking) {
        return toDtos(List.of(booking)).get(0);
    }

    public List<BookingDto> toDtos(Collection<Booking> bookings) {
        if (bookings.isEmpty()) {
            return List.of();
        }
        Map<Long, BookingSlot> slotById = slots.findAllById(
                bookings.stream().map(Booking::getSlotId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(BookingSlot::getSlotId, Function.identity()));
        Map<Long, List<BookingStation>> stationsByBooking = new HashMap<>();
        for (BookingStation s : bookingStations.findByBookingIdIn(
                bookings.stream().map(Booking::getId).toList())) {
            stationsByBooking.computeIfAbsent(s.getBookingId(), k -> new java.util.ArrayList<>()).add(s);
        }
        return bookings.stream().map(b -> {
            BookingSlot slot = slotById.get(b.getSlotId());
            List<BookingStationDto> stations = stationsByBooking.getOrDefault(b.getId(), List.of()).stream()
                    .sorted(Comparator.comparing(BookingStation::getLabel))
                    .map(s -> new BookingStationDto(s.getStationId(), s.getLabel(), s.getTier(), s.getPrice()))
                    .toList();
            return new BookingDto(b.getId(), b.getUserId(), b.getStatus().name(), toInfo(slot), stations,
                    b.getTotalAmount(), b.getHoldExpiresAt(), b.getTicketCode(),
                    b.getRefundStatus().name(), b.getCancelReason(), b.getCreatedAt());
        }).toList();
    }

    public static SlotInfo toInfo(BookingSlot s) {
        return new SlotInfo(s.getSlotId(), s.getZoneId(), s.getZoneName(), s.getGameTitle(), s.getDeviceType(),
                s.getStartTime(), s.getEndTime());
    }
}
