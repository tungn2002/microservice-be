package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publishes order lifecycle events to Kafka topics.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderKafkaProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.order-created:order-created-events}")
    private String orderCreatedTopic;

    public void sendOrderCreated(OrderCreatedEvent event) {
        String key = String.valueOf(event.orderId());
        String payload = objectMapper.writeValueAsString(event);

        kafkaTemplate.send(orderCreatedTopic, key, payload)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish OrderCreatedEvent for orderId={} to topic={}",
                                event.orderId(), orderCreatedTopic, ex);
                    } else if (result != null && result.getRecordMetadata() != null) {
                        log.info("Published OrderCreatedEvent for orderId={} to topic={} partition={} offset={}",
                                event.orderId(),
                                orderCreatedTopic,
                                result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset());
                    }
                });
    }
}
