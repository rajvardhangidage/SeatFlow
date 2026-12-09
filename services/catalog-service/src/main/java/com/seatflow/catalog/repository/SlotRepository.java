package com.seatflow.catalog.repository;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Slot;
import com.seatflow.catalog.domain.SlotStatus;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotRepository extends JpaRepository<Slot, Long> {

    @Query("""
            select s from Slot s
            where s.status = :status and s.startTime >= :from and s.startTime < :to
            order by s.startTime asc, s.zoneId asc
            """)
    List<Slot> findOpenBetween(@Param("status") SlotStatus status,
                               @Param("from") Instant from, @Param("to") Instant to);

    /** True when another slot of the same zone and device type overlaps [start, end). */
    @Query("""
            select count(s) > 0 from Slot s
            where s.zoneId = :zoneId and s.deviceType = :deviceType
              and s.startTime < :end and s.endTime > :start
            """)
    boolean existsOverlapping(@Param("zoneId") Long zoneId, @Param("deviceType") DeviceType deviceType,
                              @Param("start") Instant start, @Param("end") Instant end);
}
