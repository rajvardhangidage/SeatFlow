package com.seatflow.catalog.repository;

import com.seatflow.catalog.domain.Zone;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ZoneRepository extends JpaRepository<Zone, Long> {

    boolean existsByNameIgnoreCaseAndCityIgnoreCase(String name, String city);
}
