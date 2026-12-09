package com.seatflow.payment.messaging;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /** The oldest events not yet sent, in the order they were written. */
    List<OutboxEvent> findTop100ByPublishedAtIsNullOrderByIdAsc();

    /** For the outbox metrics: how many are waiting, and the oldest of them. */
    long countByPublishedAtIsNull();

    Optional<OutboxEvent> findFirstByPublishedAtIsNullOrderByIdAsc();
}
