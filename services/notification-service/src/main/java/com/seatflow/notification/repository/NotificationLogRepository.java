package com.seatflow.notification.repository;

import com.seatflow.notification.domain.NotificationLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationLogRepository extends JpaRepository<NotificationLog, Long> {

    List<NotificationLog> findByBookingIdOrderByIdAsc(Long bookingId);
}
