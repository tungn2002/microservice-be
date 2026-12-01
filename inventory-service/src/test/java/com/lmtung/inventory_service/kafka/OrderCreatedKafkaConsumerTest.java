package com.lmtung.inventory_service.kafka;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.service.InventorySagaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class OrderCreatedKafkaConsumerTest {

    @Mock
    private InventorySagaService inventorySagaService;

    @Mock
    private InventoryKafkaProducer inventoryKafkaProducer;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private OrderCreatedKafkaConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new OrderCreatedKafkaConsumer(inventorySagaService, inventoryKafkaProducer, objectMapper);
    }

    @Test
    void consume_whenStockDeductionSucceeds_shouldPublishConfirmedEvent() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                1L, "ORD-1", List.of(new OrderCreatedEvent.OrderItemEvent(10L, 2)), Instant.now()
        );

        consumer.consume(objectMapper.writeValueAsString(event));

        verify(inventorySagaService).processOrderDeduction(event);
        ArgumentCaptor<OrderInventoryResultEvent> resultCaptor = ArgumentCaptor.forClass(OrderInventoryResultEvent.class);
        verify(inventoryKafkaProducer).sendInventoryResult(resultCaptor.capture());

        assertThat(resultCaptor.getValue().orderId()).isEqualTo(1L);
        assertThat(resultCaptor.getValue().status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CONFIRMED);
        assertThat(resultCaptor.getValue().reason()).isNull();
    }

    @Test
    void consume_whenInsufficientStock_shouldPublishCancelledEventWithReason() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                2L, "ORD-2", List.of(new OrderCreatedEvent.OrderItemEvent(10L, 99)), Instant.now()
        );
        doThrow(new InsufficientStockException("Insufficient stock for productId: 10"))
                .when(inventorySagaService).processOrderDeduction(any());

        consumer.consume(objectMapper.writeValueAsString(event));

        ArgumentCaptor<OrderInventoryResultEvent> resultCaptor = ArgumentCaptor.forClass(OrderInventoryResultEvent.class);
        verify(inventoryKafkaProducer).sendInventoryResult(resultCaptor.capture());

        assertThat(resultCaptor.getValue().orderId()).isEqualTo(2L);
        assertThat(resultCaptor.getValue().status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CANCELLED);
        assertThat(resultCaptor.getValue().reason()).contains("Insufficient stock for productId: 10");
    }

    @Test
    void consume_whenInventoryNotFound_shouldPublishCancelledEventWithReason() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                3L, "ORD-3", List.of(new OrderCreatedEvent.OrderItemEvent(404L, 1)), Instant.now()
        );
        doThrow(new InventoryNotFoundException("Inventory not found for productId: 404"))
                .when(inventorySagaService).processOrderDeduction(any());

        consumer.consume(objectMapper.writeValueAsString(event));

        ArgumentCaptor<OrderInventoryResultEvent> resultCaptor = ArgumentCaptor.forClass(OrderInventoryResultEvent.class);
        verify(inventoryKafkaProducer).sendInventoryResult(resultCaptor.capture());

        assertThat(resultCaptor.getValue().orderId()).isEqualTo(3L);
        assertThat(resultCaptor.getValue().status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CANCELLED);
        assertThat(resultCaptor.getValue().reason()).contains("404");
    }

    @Test
    void consume_whenUnexpectedErrorOccurs_shouldPublishCancelledEvent() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                4L, "ORD-4", List.of(new OrderCreatedEvent.OrderItemEvent(10L, 1)), Instant.now()
        );
        doThrow(new RuntimeException("DB lock timeout"))
                .when(inventorySagaService).processOrderDeduction(any());

        consumer.consume(objectMapper.writeValueAsString(event));

        ArgumentCaptor<OrderInventoryResultEvent> resultCaptor = ArgumentCaptor.forClass(OrderInventoryResultEvent.class);
        verify(inventoryKafkaProducer).sendInventoryResult(resultCaptor.capture());

        assertThat(resultCaptor.getValue().orderId()).isEqualTo(4L);
        assertThat(resultCaptor.getValue().status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CANCELLED);
        assertThat(resultCaptor.getValue().reason()).contains("DB lock timeout");
    }

    @Test
    void consume_whenMalformedJson_shouldIgnoreWithoutThrowing() {
        consumer.consume("{invalid-json");

        verifyNoInteractions(inventorySagaService, inventoryKafkaProducer);
    }
}
