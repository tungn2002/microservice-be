package com.lmtung.inventory_service.repository;

import com.lmtung.inventory_service.model.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    @Modifying
    @Query("DELETE FROM OutboxEvent e WHERE e.createdAt < :cutoff")
    int deleteCreatedBefore(@Param("cutoff") Instant cutoff);
}
