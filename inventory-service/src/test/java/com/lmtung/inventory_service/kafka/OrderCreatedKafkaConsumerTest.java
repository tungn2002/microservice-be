package com.lmtung.inventory_service.kafka;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.service.InventorySagaService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class OrderCreatedKafkaConsumerTest {

    @Mock
    private InventorySagaService inventorySagaService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private OrderCreatedKafkaConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new OrderCreatedKafkaConsumer(inventorySagaService, objectMapper);
    }

    @Test
    void consume_whenStockDeductionSucceeds_shouldDelegateWithDebeziumEventId() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                1L, "ORD-1", List.of(new OrderCreatedEvent.OrderItemEvent(10L, 2)), Instant.now()
        );
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-created-events", 0, 0L, "1", objectMapper.writeValueAsString(event)
        );
        record.headers().add("id", "evt-1".getBytes(StandardCharsets.UTF_8));

        consumer.consume(record);

        verify(inventorySagaService).processOrderDeduction(event, "evt-1");
        verify(inventorySagaService, never()).recordCancelledOutcome(any(), any(), any());
    }

    @Test
    void consume_whenInsufficientStock_shouldRecordCancelledOutcome() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                2L, "ORD-2", List.of(new OrderCreatedEvent.OrderItemEvent(10L, 99)), Instant.now()
        );
        doThrow(new InsufficientStockException("Insufficient stock for productId: 10"))
                .when(inventorySagaService).processOrderDeduction(any(), any());

        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-created-events", 0, 0L, "2", objectMapper.writeValueAsString(event)
        );
        record.headers().add("id", "evt-2".getBytes(StandardCharsets.UTF_8));

        consumer.consume(record);

        verify(inventorySagaService).recordCancelledOutcome(
                eq(event), eq("evt-2"), eq("Insufficient stock for productId: 10")
        );
    }

    @Test
    void consume_whenInventoryNotFound_shouldRecordCancelledOutcome() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                3L, "ORD-3", List.of(new OrderCreatedEvent.OrderItemEvent(404L, 1)), Instant.now()
        );
        doThrow(new InventoryNotFoundException("Inventory not found for productId: 404"))
                .when(inventorySagaService).processOrderDeduction(any(), any());

        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-created-events", 0, 0L, "3", objectMapper.writeValueAsString(event)
        );

        consumer.consume(record);

        verify(inventorySagaService).recordCancelledOutcome(
                eq(event), isNull(), eq("Inventory not found for productId: 404")
        );
    }

    @Test
    void consume_whenUnexpectedErrorOccurs_shouldPropagateWithoutCancelling() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                4L, "ORD-4", List.of(new OrderCreatedEvent.OrderItemEvent(10L, 1)), Instant.now()
        );
        doThrow(new RuntimeException("DB lock timeout"))
                .when(inventorySagaService).processOrderDeduction(any(), any());

        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-created-events", 0, 0L, "4", objectMapper.writeValueAsString(event)
        );

        assertThatThrownBy(() -> consumer.consume(record))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("DB lock timeout");

        verify(inventorySagaService, never()).recordCancelledOutcome(any(), any(), any());
    }

    @Test
    void consume_whenMalformedJson_shouldThrowJacksonException() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-created-events", 0, 0L, "5", "{invalid-json"
        );

        assertThatThrownBy(() -> consumer.consume(record))
                .isInstanceOf(JacksonException.class);

        verifyNoInteractions(inventorySagaService);
    }
}
