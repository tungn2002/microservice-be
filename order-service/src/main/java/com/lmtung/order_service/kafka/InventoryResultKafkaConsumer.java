package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.service.OrderSagaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

/**
 * Consumes inventory deduction results from Kafka (published via Debezium Outbox)
 * to finalize order status, leaving transient and poison-pill errors to the retry/DLT handler.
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
    public void consume(ConsumerRecord<String, String> record) {
        if (record == null) {
            throw new IllegalArgumentException("Kafka ConsumerRecord must not be null");
        }
        String eventId = extractEventId(record);
        OrderInventoryResultEvent event = objectMapper.readValue(record.value(), OrderInventoryResultEvent.class);
        orderSagaService.handleInventoryResult(event, eventId);
    }

    private String extractEventId(ConsumerRecord<String, String> record) {
        Header idHeader = record.headers().lastHeader("id");
        if (idHeader == null || idHeader.value() == null) {
            return null;
        }
        return new String(idHeader.value(), StandardCharsets.UTF_8);
    }
}
