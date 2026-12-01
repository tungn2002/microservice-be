package com.lmtung.order_service.service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.event.OrderCreatedEvent;
import com.lmtung.order_service.exception.OrderNotFoundException;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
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
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private OrderService orderService;

    @Test
    void placeOrder_shouldSaveOrderWithPendingStatusAndPublishOrderCreatedEvent() {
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
        assertThat(savedArgument.getOrderLineItemsList().get(0).getProductId()).isEqualTo(10L);
        assertThat(savedArgument.getOrderLineItemsList().get(0).getPrice()).isEqualByComparingTo("120.00");
        assertThat(savedArgument.getOrderLineItemsList().get(0).getQuantity()).isEqualTo(2);

        ArgumentCaptor<OrderCreatedEvent> eventCaptor = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());

        OrderCreatedEvent publishedEvent = eventCaptor.getValue();
        assertThat(publishedEvent.orderId()).isEqualTo(1L);
        assertThat(publishedEvent.orderNumber()).isEqualTo(savedArgument.getOrderNumber());
        assertThat(publishedEvent.items()).containsExactly(
                new OrderCreatedEvent.OrderItemEvent(10L, 2),
                new OrderCreatedEvent.OrderItemEvent(20L, 1)
        );
        assertThat(publishedEvent.createdAt()).isNotNull();

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.orderNumber()).isEqualTo(savedArgument.getOrderNumber());
        assertThat(response.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.cancelReason()).isNull();
        assertThat(response.orderLineItemsList()).hasSize(2);
        assertThat(response.orderLineItemsList().get(1).productId()).isEqualTo(20L);
        assertThat(response.orderLineItemsList().get(1).price()).isEqualByComparingTo("49.50");
        assertThat(response.orderLineItemsList().get(1).quantity()).isEqualTo(1);
    }

    @Test
    void placeOrder_withCustomOrderNumber_shouldUseProvidedOrderNumber() {
        String customUuid = "22222222-2222-4222-8222-222222222222";
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("120.00"), 1)
        ));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(9L);
            return order;
        });

        OrderResponse response = orderService.placeOrder(request, customUuid);

        assertThat(response.orderNumber()).isEqualTo(customUuid);
        assertThat(response.status()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void placeOrder_whenOrderNumberBlank_shouldThrowIllegalArgumentException() {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("120.00"), 1)
        ));

        assertThatThrownBy(() -> orderService.placeOrder(request, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Order number");

        verifyNoInteractions(orderRepository, eventPublisher);
    }

    @Test
    void placeOrder_whenRequestIsNull_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> orderService.placeOrder(null, "11111111-1111-4111-8111-111111111111"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be null");

        verifyNoInteractions(orderRepository, eventPublisher);
    }

    @Test
    void placeOrder_whenLineItemsEmpty_shouldThrowIllegalArgumentException() {
        OrderRequest emptyRequest = new OrderRequest(List.of());

        assertThatThrownBy(() -> orderService.placeOrder(emptyRequest, "11111111-1111-4111-8111-111111111111"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one item");

        verifyNoInteractions(orderRepository, eventPublisher);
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
        assertThat(response.orderNumber()).isEqualTo("ORD-5");
        assertThat(response.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(response.orderLineItemsList()).hasSize(1);
        assertThat(response.orderLineItemsList().get(0).productId()).isEqualTo(10L);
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
