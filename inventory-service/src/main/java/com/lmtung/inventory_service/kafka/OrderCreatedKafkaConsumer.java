package com.lmtung.inventory_service.kafka;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.service.InventorySagaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes OrderCreatedEvent outside any DB transaction and separates business rejections
 * from technical failures so transient errors are retried or routed to the DLT under AckMode.RECORD.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedKafkaConsumer {

    private final InventorySagaService inventorySagaService;
    private final InventoryKafkaProducer inventoryKafkaProducer;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "${app.kafka.topics.order-created:order-created-events}",
            groupId = "${spring.kafka.consumer.group-id:inventory-service-group}"
    )
    public void consume(String message) {
        OrderCreatedEvent event = objectMapper.readValue(message, OrderCreatedEvent.class);
        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException("OrderCreatedEvent and orderId must not be null");
        }

        handleOrderCreatedEvent(event);
    }

    public void handleOrderCreatedEvent(OrderCreatedEvent event) {
        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException("OrderCreatedEvent and orderId must not be null");
        }
        try {
            inventorySagaService.processOrderDeduction(event);
            inventoryKafkaProducer.sendInventoryResult(OrderInventoryResultEvent.confirmed(event));
        } catch (InsufficientStockException | InventoryNotFoundException | IllegalArgumentException ex) {
            log.warn("Stock deduction rejected for orderId={}: {}", event.orderId(), ex.getMessage());
            inventoryKafkaProducer.sendInventoryResult(
                    OrderInventoryResultEvent.cancelled(event, ex.getMessage())
            );
        }
    }
}
