package com.lmtung.inventory_service.kafka;

import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.exception.KafkaPublishException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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

    @Value("${app.kafka.producer.send-timeout-ms:5000}")
    private long sendTimeoutMs = 5000L;

    public void sendInventoryResult(OrderInventoryResultEvent event) {
        String key = String.valueOf(event.orderId());
        String payload = objectMapper.writeValueAsString(event);

        try {
            SendResult<String, String> result = kafkaTemplate.send(orderInventoryTopic, key, payload)
                    .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
            if (result != null && result.getRecordMetadata() != null) {
                log.info("Published OrderInventoryResultEvent for orderId={} status={} to topic={} partition={} offset={}",
                        event.orderId(),
                        event.status(),
                        orderInventoryTopic,
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new KafkaPublishException(
                    "Interrupted while publishing OrderInventoryResultEvent for orderId=" + event.orderId(), ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new KafkaPublishException(
                    "Failed to publish OrderInventoryResultEvent for orderId=" + event.orderId(), ex);
        }
    }
}
