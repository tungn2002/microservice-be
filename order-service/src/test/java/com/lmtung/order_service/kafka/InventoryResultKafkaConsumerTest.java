package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.service.OrderSagaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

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

        consumer.consume(objectMapper.writeValueAsString(event));

        verify(orderSagaService).handleInventoryResult(event);
    }

    @Test
    void consume_whenMalformedJson_shouldThrowJacksonException() {
        assertThatThrownBy(() -> consumer.consume("not-json"))
                .isInstanceOf(JacksonException.class);

        verifyNoInteractions(orderSagaService);
    }

    @Test
    void consume_whenInvalidEvent_shouldThrowIllegalArgumentException() {
        OrderInventoryResultEvent invalidEvent = new OrderInventoryResultEvent(
                null, "ORD-10", OrderStatus.CONFIRMED, null, Instant.now()
        );
        doThrow(new IllegalArgumentException("orderId must not be null"))
                .when(orderSagaService).handleInventoryResult(any());

        String payload = objectMapper.writeValueAsString(invalidEvent);
        assertThatThrownBy(() -> consumer.consume(payload))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void consume_whenTransientFailure_shouldPropagate() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                10L, "ORD-10", OrderStatus.CONFIRMED, null, Instant.now()
        );
        doThrow(new RuntimeException("DB connection lost"))
                .when(orderSagaService).handleInventoryResult(any());

        String payload = objectMapper.writeValueAsString(event);
        assertThatThrownBy(() -> consumer.consume(payload))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("DB connection lost");
    }
}
