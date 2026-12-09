package com.seatflow.booking.repository;

import com.seatflow.booking.domain.BookingSlot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingSlotRepository extends JpaRepository<BookingSlot, Long> {
}
