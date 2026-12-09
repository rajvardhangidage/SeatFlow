package com.seatflow.catalog.repository;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Game;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameRepository extends JpaRepository<Game, Long> {

    List<Game> findAllByOrderByTitleAsc();

    List<Game> findByDeviceTypeOrderByTitleAsc(DeviceType deviceType);

    boolean existsByTitleIgnoreCase(String title);
}
