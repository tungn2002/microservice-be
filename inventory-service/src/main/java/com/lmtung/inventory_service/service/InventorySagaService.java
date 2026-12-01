package com.lmtung.inventory_service.service;

import com.lmtung.inventory_service.config.TraceparentProvider;
import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.model.OutboxEvent;
import com.lmtung.inventory_service.model.ProcessedOrder;
import com.lmtung.inventory_service.repository.OutboxEventRepository;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Coordinates transactional stock deduction, idempotent inbox tracking, and outbox recording.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventorySagaService {

    private final InventoryService inventoryService;
    private final ProcessedOrderRepository processedOrderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final TraceparentProvider traceparentProvider;

    @Value("${app.kafka.topics.order-inventory:order-inventory-events}")
    private String orderInventoryTopic = "order-inventory-events";

    @Transactional
    public void processOrderDeduction(OrderCreatedEvent event) {
        processOrderDeduction(event, null);
    }

    @Transactional
    public void processOrderDeduction(OrderCreatedEvent event, String eventId) {
        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException("OrderCreatedEvent and orderId must not be null");
        }
        if (event.items() == null || event.items().isEmpty()) {
            throw new IllegalArgumentException("OrderCreatedEvent must contain at least one item");
        }

        if (isAlreadyProcessed(event.orderId(), eventId)) {
            log.info("Order {} (eventId={}) already processed by inventory-service; skipping duplicate deduction",
                    event.orderId(), eventId);
            return;
        }

        List<InventoryItemRequest> items = event.items().stream()
                .map(item -> new InventoryItemRequest(item.productId(), item.quantity()))
                .toList();

        inventoryService.deductStock(new InventoryDeductRequest(items));

        processedOrderRepository.save(ProcessedOrder.builder()
                .orderId(event.orderId())
                .eventId(normalizeEventId(eventId))
                .status("CONFIRMED")
                .processedAt(Instant.now())
                .build());

        saveOutboxEvent(OrderInventoryResultEvent.confirmed(event), "OrderInventoryConfirmed");
    }

    @Transactional
    public void recordCancelledOutcome(OrderCreatedEvent event, String eventId, String reason) {
        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException("OrderCreatedEvent and orderId must not be null");
        }
        if (isAlreadyProcessed(event.orderId(), eventId)) {
            log.info("Order {} (eventId={}) already recorded in inventory-service; skipping duplicate cancellation",
                    event.orderId(), eventId);
            return;
        }

        processedOrderRepository.save(ProcessedOrder.builder()
                .orderId(event.orderId())
                .eventId(normalizeEventId(eventId))
                .status("CANCELLED")
                .reason(reason)
                .processedAt(Instant.now())
                .build());

        saveOutboxEvent(OrderInventoryResultEvent.cancelled(event, reason), "OrderInventoryCancelled");
    }

    private boolean isAlreadyProcessed(Long orderId, String eventId) {
        String normalizedEventId = normalizeEventId(eventId);
        if (normalizedEventId != null && processedOrderRepository.existsByEventId(normalizedEventId)) {
            return true;
        }
        return processedOrderRepository.existsByOrderId(orderId);
    }

    private String normalizeEventId(String eventId) {
        return (eventId == null || eventId.isBlank()) ? null : eventId;
    }

    private void saveOutboxEvent(OrderInventoryResultEvent resultEvent, String eventType) {
        OutboxEvent outboxEvent = OutboxEvent.builder()
                .id(UUID.randomUUID().toString())
                .aggregateType("OrderInventory")
                .aggregateId(String.valueOf(resultEvent.orderId()))
                .eventType(eventType)
                .routeTopic(orderInventoryTopic)
                .payload(objectMapper.writeValueAsString(resultEvent))
                .traceparent(traceparentProvider.currentTraceparent())
                .createdAt(Instant.now())
                .build();
        outboxEventRepository.save(outboxEvent);
    }
}
