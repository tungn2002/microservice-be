package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.service.OrderSagaService;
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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class InventoryResultKafkaConsumerTest {

    @Mock
    private OrderSagaService orderSagaService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private InventoryResultKafkaConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new InventoryResultKafkaConsumer(orderSagaService, objectMapper);
    }

    @Test
    void consume_whenValidPayload_shouldDelegateToOrderSagaService() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                10L, "ORD-10", OrderStatus.CONFIRMED, null, Instant.now()
        );
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-inventory-events", 0, 0L, "10", objectMapper.writeValueAsString(event)
        );
        record.headers().add("id", "evt-10".getBytes(StandardCharsets.UTF_8));

        consumer.consume(record);

        verify(orderSagaService).handleInventoryResult(event, "evt-10");
    }

    @Test
    void consume_whenMalformedJson_shouldThrowJacksonException() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-inventory-events", 0, 0L, "10", "not-json"
        );

        assertThatThrownBy(() -> consumer.consume(record))
                .isInstanceOf(JacksonException.class);

        verifyNoInteractions(orderSagaService);
    }

    @Test
    void consume_whenInvalidEvent_shouldThrowIllegalArgumentException() {
        OrderInventoryResultEvent invalidEvent = new OrderInventoryResultEvent(
                null, "ORD-10", OrderStatus.CONFIRMED, null, Instant.now()
        );
        doThrow(new IllegalArgumentException("orderId must not be null"))
                .when(orderSagaService).handleInventoryResult(any(), any());

        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-inventory-events", 0, 0L, "10", objectMapper.writeValueAsString(invalidEvent)
        );
        assertThatThrownBy(() -> consumer.consume(record))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void consume_whenTransientFailure_shouldPropagate() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                10L, "ORD-10", OrderStatus.CONFIRMED, null, Instant.now()
        );
        doThrow(new RuntimeException("DB connection lost"))
                .when(orderSagaService).handleInventoryResult(any(), any());

        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "order-inventory-events", 0, 0L, "10", objectMapper.writeValueAsString(event)
        );
        assertThatThrownBy(() -> consumer.consume(record))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("DB connection lost");
    }
}
