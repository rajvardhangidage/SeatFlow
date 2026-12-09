package com.seatflow.booking.repository;

import com.seatflow.booking.domain.SlotStation;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotStationRepository extends JpaRepository<SlotStation, Long> {

    List<SlotStation> findBySlotIdOrderByGridRowAscGridColAsc(Long slotId);

    /**
     * Locks the wanted stations of a slot (SELECT ... FOR UPDATE) in station id order. Always locking
     * in the same order means two requests that want overlapping stations queue up instead of
     * deadlocking, and the one that waits sees the winner's change once the lock is released.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select ss from SlotStation ss
            where ss.slotId = :slotId and ss.stationId in :stationIds
            order by ss.stationId
            """)
    List<SlotStation> lockStations(@Param("slotId") Long slotId, @Param("stationIds") Collection<Long> stationIds);

    /** Locks the stations a booking currently owns, in station id order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ss from SlotStation ss where ss.bookingId = :bookingId order by ss.stationId")
    List<SlotStation> lockByBooking(@Param("bookingId") Long bookingId);
}
