package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.service.OrderSagaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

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
    void consume_whenMalformedJson_shouldIgnoreWithoutThrowing() {
        consumer.consume("not-json");

        verifyNoInteractions(orderSagaService);
    }
}
