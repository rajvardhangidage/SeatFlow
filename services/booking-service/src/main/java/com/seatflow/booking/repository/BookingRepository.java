package com.seatflow.booking.repository;

import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByIdAndUserId(Long id, Long userId);

    /** SELECT ... FOR UPDATE: nobody else can change this booking until our transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    List<Booking> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    /** Pending bookings whose hold has run out, oldest first. */
    @Query("""
            select b.id from Booking b
            where b.status in (com.seatflow.booking.domain.BookingStatus.PENDING_PAYMENT,
                               com.seatflow.booking.domain.BookingStatus.PAYMENT_PROCESSING)
              and b.holdExpiresAt <= :now
            order by b.holdExpiresAt asc
            """)
    List<Long> findDueForExpiry(@Param("now") Instant now, Pageable pageable);

    /** The user's own pending bookings for this slot whose hold is already over (locked for update). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from Booking b
            where b.userId = :userId and b.slotId = :slotId
              and b.status in (com.seatflow.booking.domain.BookingStatus.PENDING_PAYMENT,
                               com.seatflow.booking.domain.BookingStatus.PAYMENT_PROCESSING)
              and b.holdExpiresAt <= :now
            order by b.id
            """)
    List<Booking> lockStaleHolds(@Param("userId") Long userId, @Param("slotId") Long slotId,
                                 @Param("now") Instant now);

    Page<Booking> findByStatus(BookingStatus status, Pageable pageable);
}
