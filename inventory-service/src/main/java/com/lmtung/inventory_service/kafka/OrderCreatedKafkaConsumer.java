package com.lmtung.inventory_service.kafka;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.service.InventorySagaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

/**
 * Consumes OrderCreatedEvent from Kafka (published via Debezium Outbox), separates business rejections
 * from technical failures, and records saga outcomes into the transactional outbox.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedKafkaConsumer {

    private final InventorySagaService inventorySagaService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "${app.kafka.topics.order-created:order-created-events}",
            groupId = "${spring.kafka.consumer.group-id:inventory-service-group}"
    )
    public void consume(ConsumerRecord<String, String> record) {
        if (record == null) {
            throw new IllegalArgumentException("Kafka ConsumerRecord must not be null");
        }
        String eventId = extractEventId(record);
        OrderCreatedEvent event = objectMapper.readValue(record.value(), OrderCreatedEvent.class);
        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException("OrderCreatedEvent and orderId must not be null");
        }

        handleOrderCreatedEvent(event, eventId);
    }

    private void handleOrderCreatedEvent(OrderCreatedEvent event, String eventId) {
        try {
            inventorySagaService.processOrderDeduction(event, eventId);
        } catch (InsufficientStockException | InventoryNotFoundException | IllegalArgumentException ex) {
            log.warn("Stock deduction rejected for orderId={}: {}", event.orderId(), ex.getMessage());
            inventorySagaService.recordCancelledOutcome(event, eventId, ex.getMessage());
        }
    }

    private String extractEventId(ConsumerRecord<String, String> record) {
        Header idHeader = record.headers().lastHeader("id");
        if (idHeader == null || idHeader.value() == null) {
            return null;
        }
        return new String(idHeader.value(), StandardCharsets.UTF_8);
    }
}
