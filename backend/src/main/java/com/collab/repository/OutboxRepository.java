package com.collab.repository;

import com.collab.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Claims pending outbox rows with SKIP LOCKED so multiple backend instances
     * can relay concurrently without publishing the same event twice.
     */
    @Query(value = """
            select * from outbox_events
            where status = 'PENDING' and next_attempt_at <= now()
            order by created_at asc
            limit :limit
            for update skip locked
            """, nativeQuery = true)
    List<OutboxEvent> lockPending(@Param("limit") int limit);

    long countByStatus(OutboxEvent.Status status);
}
