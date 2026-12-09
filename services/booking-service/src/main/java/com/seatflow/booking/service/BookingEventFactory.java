package com.seatflow.booking.service;

import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingSlot;
import com.seatflow.booking.domain.BookingStation;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.repository.BookingSlotRepository;
import com.seatflow.booking.repository.BookingStationRepository;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Builds the event payloads that describe a booking: who, what, when. Reads, never writes. */
@Component
public class BookingEventFactory {

    private final BookingSlotRepository slots;
    private final BookingStationRepository bookingStations;

    public BookingEventFactory(BookingSlotRepository slots, BookingStationRepository bookingStations) {
        this.slots = slots;
        this.bookingStations = bookingStations;
    }

    public Events.BookingConfirmed confirmed(Booking b) {
        BookingSlot slot = slots.findById(b.getSlotId()).orElseThrow();
        List<String> labels = bookingStations.findByBookingId(b.getId()).stream()
                .map(BookingStation::getLabel).sorted(Comparator.naturalOrder()).toList();
        return new Events.BookingConfirmed(b.getId(), b.getUserId(), b.getContactEmail(), b.getTicketCode(),
                slot.getZoneName(), slot.getGameTitle(), slot.getStartTime().toString(), labels, b.getTotalAmount());
    }

    public Events.BookingCancelled cancelled(Booking b, boolean refundNeeded) {
        BookingSlot slot = slots.findById(b.getSlotId()).orElseThrow();
        return new Events.BookingCancelled(b.getId(), b.getUserId(), b.getContactEmail(), b.getCancelReason(),
                b.getPaymentId(), refundNeeded, slot.getZoneName(), slot.getGameTitle(),
                slot.getStartTime().toString());
    }
}
