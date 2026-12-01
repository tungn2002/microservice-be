package com.lmtung.inventory_service.service;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.model.ProcessedOrder;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Coordinates transactional stock deduction with idempotency tracking for order events.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventorySagaService {

    private final InventoryService inventoryService;
    private final ProcessedOrderRepository processedOrderRepository;

    @Transactional
    public void processOrderDeduction(OrderCreatedEvent event) {
        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException("OrderCreatedEvent and orderId must not be null");
        }
        if (event.items() == null || event.items().isEmpty()) {
            throw new IllegalArgumentException("OrderCreatedEvent must contain at least one item");
        }

        if (processedOrderRepository.existsByOrderId(event.orderId())) {
            log.info("Order {} already processed by inventory-service; skipping duplicate deduction", event.orderId());
            return;
        }

        List<InventoryItemRequest> items = event.items().stream()
                .map(item -> new InventoryItemRequest(item.productId(), item.quantity()))
                .toList();

        inventoryService.deductStock(new InventoryDeductRequest(items));

        processedOrderRepository.save(ProcessedOrder.builder()
                .orderId(event.orderId())
                .status("CONFIRMED")
                .processedAt(Instant.now())
                .build());
    }
}
