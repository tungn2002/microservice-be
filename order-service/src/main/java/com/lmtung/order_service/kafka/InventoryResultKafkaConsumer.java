package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.service.OrderSagaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes inventory deduction results from Kafka to finalize order status.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryResultKafkaConsumer {

    private final OrderSagaService orderSagaService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "${app.kafka.topics.order-inventory:order-inventory-events}",
            groupId = "${spring.kafka.consumer.group-id:order-service-group}"
    )
    public void consume(String message) {
        OrderInventoryResultEvent event;
        try {
            event = objectMapper.readValue(message, OrderInventoryResultEvent.class);
        } catch (JacksonException ex) {
            log.error("Failed to deserialize OrderInventoryResultEvent payload: {}", message, ex);
            return;
        }

        try {
            orderSagaService.handleInventoryResult(event);
        } catch (IllegalArgumentException ex) {
            log.warn("Rejected invalid OrderInventoryResultEvent: {}", ex.getMessage());
        }
    }
}
