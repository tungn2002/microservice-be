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
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes OrderCreatedEvent outside any DB transaction so that both committed deductions
 * and rolled-back failures reliably publish the saga outcome event to Kafka.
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
        OrderCreatedEvent event;
        try {
            event = objectMapper.readValue(message, OrderCreatedEvent.class);
        } catch (JacksonException ex) {
            log.error("Failed to deserialize OrderCreatedEvent payload: {}", message, ex);
            return;
        }

        handleOrderCreatedEvent(event);
    }

    public void handleOrderCreatedEvent(OrderCreatedEvent event) {
        try {
            inventorySagaService.processOrderDeduction(event);
            inventoryKafkaProducer.sendInventoryResult(OrderInventoryResultEvent.confirmed(event));
        } catch (InsufficientStockException | InventoryNotFoundException | IllegalArgumentException ex) {
            log.warn("Stock deduction rejected for orderId={}: {}",
                    event != null ? event.orderId() : null, ex.getMessage());
            if (event != null && event.orderId() != null) {
                inventoryKafkaProducer.sendInventoryResult(
                        OrderInventoryResultEvent.cancelled(event, ex.getMessage())
                );
            }
        } catch (Exception ex) {
            log.error("Unexpected error while processing OrderCreatedEvent for orderId={}",
                    event != null ? event.orderId() : null, ex);
            if (event != null && event.orderId() != null) {
                inventoryKafkaProducer.sendInventoryResult(
                        OrderInventoryResultEvent.cancelled(event, "Inventory processing error: " + ex.getMessage())
                );
            }
        }
    }
}
