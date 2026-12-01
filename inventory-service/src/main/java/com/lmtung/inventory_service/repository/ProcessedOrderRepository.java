package com.lmtung.inventory_service.repository;

import com.lmtung.inventory_service.model.ProcessedOrder;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedOrderRepository extends JpaRepository<ProcessedOrder, Long> {

    boolean existsByOrderId(Long orderId);

    boolean existsByEventId(String eventId);
}
