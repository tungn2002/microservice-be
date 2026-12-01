package com.lmtung.order_service.service;

import com.lmtung.order_service.config.TraceparentProvider;
import com.lmtung.order_service.dto.IdempotentOrderResult;
import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.event.OrderCreatedEvent;
import com.lmtung.order_service.exception.OrderNotFoundException;
import com.lmtung.order_service.model.IdempotencyRecord;
import com.lmtung.order_service.model.IdempotencyStatus;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.model.OutboxEvent;
import com.lmtung.order_service.repository.IdempotencyRecordRepository;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Mock
    private TraceparentProvider traceparentProvider;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository, outboxEventRepository, idempotencyRecordRepository, objectMapper, traceparentProvider
        );
    }

    @Test
    void placeOrder_shouldSaveOrderWithPendingStatusAndRecordOutboxEvent() {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("120.00"), 2),
                new OrderLineItemsDto(20L, new BigDecimal("49.50"), 1)
        ));

        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(1L);
            List<OrderLineItems> items = order.getOrderLineItemsList();
            for (int i = 0; i < items.size(); i++) {
                items.get(i).setId((long) (i + 1));
            }
            return order;
        });

        String orderNumber = UUID.randomUUID().toString();
        OrderResponse response = orderService.placeOrder(request, orderNumber);

        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(orderCaptor.capture());

        Order savedArgument = orderCaptor.getValue();
        assertThat(savedArgument.getOrderNumber()).isEqualTo(orderNumber);
        assertThat(savedArgument.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(savedArgument.getOrderLineItemsList()).hasSize(2);

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());

        OutboxEvent outbox = outboxCaptor.getValue();
        assertThat(outbox.getId()).isNotBlank();
        assertThat(outbox.getAggregateType()).isEqualTo("Order");
        assertThat(outbox.getAggregateId()).isEqualTo("1");
        assertThat(outbox.getEventType()).isEqualTo("OrderCreated");
        assertThat(outbox.getRouteTopic()).isEqualTo("order-created-events");

        OrderCreatedEvent event = objectMapper.readValue(outbox.getPayload(), OrderCreatedEvent.class);
        assertThat(event.orderId()).isEqualTo(1L);
        assertThat(event.orderNumber()).isEqualTo(orderNumber);
        assertThat(event.items()).containsExactly(
                new OrderCreatedEvent.OrderItemEvent(10L, 2),
                new OrderCreatedEvent.OrderItemEvent(20L, 1)
        );

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.orderLineItemsList()).hasSize(2);
    }

    @Test
    void placeOrderIdempotent_shouldSaveIdempotencyRecordOrderAndOutbox() {
        String uuid = "22222222-2222-4222-8222-222222222222";
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("120.00"), 1)
        ));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(9L);
            order.getOrderLineItemsList().get(0).setId(91L);
            return order;
        });

        IdempotentOrderResult result = orderService.placeOrderIdempotent(
                request, uuid, "hash-abc", Instant.now().plusSeconds(3600)
        );

        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.replayed()).isFalse();
        assertThat(result.orderResponse().id()).isEqualTo(9L);

        verify(idempotencyRecordRepository).saveAndFlush(any(IdempotencyRecord.class));
        ArgumentCaptor<IdempotencyRecord> completedCaptor = ArgumentCaptor.forClass(IdempotencyRecord.class);
        verify(idempotencyRecordRepository).save(completedCaptor.capture());

        IdempotencyRecord completed = completedCaptor.getValue();
        assertThat(completed.getIdempotencyKey()).isEqualTo(uuid);
        assertThat(completed.getRequestHash()).isEqualTo("hash-abc");
        assertThat(completed.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);
        assertThat(completed.getOrderId()).isEqualTo(9L);
        assertThat(completed.getResponseStatus()).isEqualTo(201);
        assertThat(objectMapper.readValue(completed.getResponseBody(), OrderResponse.class))
                .isEqualTo(result.orderResponse());
        verify(outboxEventRepository).save(any(OutboxEvent.class));
    }

    @Test
    void placeOrder_whenOrderNumberBlank_shouldThrowIllegalArgumentException() {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("120.00"), 1)
        ));

        assertThatThrownBy(() -> orderService.placeOrder(request, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Order number");

        verifyNoInteractions(orderRepository, outboxEventRepository);
    }

    @Test
    void placeOrder_whenRequestIsNull_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> orderService.placeOrder(null, "11111111-1111-4111-8111-111111111111"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be null");

        verifyNoInteractions(orderRepository, outboxEventRepository);
    }

    @Test
    void placeOrder_whenLineItemsEmpty_shouldThrowIllegalArgumentException() {
        OrderRequest emptyRequest = new OrderRequest(List.of());

        assertThatThrownBy(() -> orderService.placeOrder(emptyRequest, "11111111-1111-4111-8111-111111111111"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one item");

        verifyNoInteractions(orderRepository, outboxEventRepository);
    }

    @Test
    void getOrderById_whenFound_shouldReturnOrderResponse() {
        Order order = Order.builder()
                .id(5L)
                .orderNumber("ORD-5")
                .status(OrderStatus.CONFIRMED)
                .orderLineItemsList(List.of(
                        OrderLineItems.builder().id(11L).productId(10L).price(new BigDecimal("50.00")).quantity(2).build()
                ))
                .build();

        when(orderRepository.findById(5L)).thenReturn(Optional.of(order));

        OrderResponse response = orderService.getOrderById(5L);

        assertThat(response.id()).isEqualTo(5L);
        assertThat(response.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(response.orderLineItemsList()).hasSize(1);
    }

    @Test
    void getOrderById_whenMissing_shouldThrowOrderNotFoundException() {
        when(orderRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrderById(99L))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void getOrderById_whenInvalidId_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> orderService.getOrderById(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");

        verifyNoInteractions(orderRepository);
    }
}
