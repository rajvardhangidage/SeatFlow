package com.seatflow.catalog.repository;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Station;
import com.seatflow.catalog.domain.StationStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StationRepository extends JpaRepository<Station, Long> {

    List<Station> findByZoneIdAndStatusOrderByGridRowAscGridColAsc(Long zoneId, StationStatus status);

    List<Station> findByZoneIdAndDeviceTypeAndStatusOrderByGridRowAscGridColAsc(
            Long zoneId, DeviceType deviceType, StationStatus status);

    @Query("""
            select new com.seatflow.catalog.repository.StationCount(s.zoneId, s.deviceType, count(s))
            from Station s
            where s.status = :status
            group by s.zoneId, s.deviceType
            """)
    List<StationCount> countActiveByZoneAndDevice(@Param("status") StationStatus status);

    boolean existsByZoneIdAndLabelIgnoreCase(Long zoneId, String label);

    boolean existsByZoneIdAndGridRowAndGridCol(Long zoneId, int gridRow, int gridCol);
}
