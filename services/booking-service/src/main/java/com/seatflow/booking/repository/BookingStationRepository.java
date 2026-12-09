package com.seatflow.booking.repository;

import com.seatflow.booking.domain.BookingStation;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingStationRepository extends JpaRepository<BookingStation, Long> {

    List<BookingStation> findByBookingId(Long bookingId);

    List<BookingStation> findByBookingIdIn(Collection<Long> bookingIds);
}
