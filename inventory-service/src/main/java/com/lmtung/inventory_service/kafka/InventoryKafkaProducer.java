package com.lmtung.inventory_service.kafka;

import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publishes inventory deduction outcomes back to order-service.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryKafkaProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.order-inventory:order-inventory-events}")
    private String orderInventoryTopic;

    public void sendInventoryResult(OrderInventoryResultEvent event) {
        String key = String.valueOf(event.orderId());
        String payload = objectMapper.writeValueAsString(event);

        kafkaTemplate.send(orderInventoryTopic, key, payload)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish OrderInventoryResultEvent for orderId={} status={} to topic={}",
                                event.orderId(), event.status(), orderInventoryTopic, ex);
                    } else if (result != null && result.getRecordMetadata() != null) {
                        log.info("Published OrderInventoryResultEvent for orderId={} status={} to topic={} partition={} offset={}",
                                event.orderId(),
                                event.status(),
                                orderInventoryTopic,
                                result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset());
                    }
                });
    }
}
