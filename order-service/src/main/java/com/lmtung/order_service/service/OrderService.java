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
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public OrderResponse placeOrder(OrderRequest orderRequest, String orderNumber) {
        if (orderRequest == null) {
            throw new IllegalArgumentException("OrderRequest must not be null");
        }
        if (orderRequest.orderLineItemsDtoList() == null || orderRequest.orderLineItemsDtoList().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one item");
        }
        if (orderNumber == null || orderNumber.isBlank()) {
            throw new IllegalArgumentException("Order number must not be blank");
        }

        List<OrderLineItems> lineItems = orderRequest.orderLineItemsDtoList().stream()
                .map(this::mapToEntity)
                .toList();

        Order order = Order.builder()
                .orderNumber(orderNumber)
                .status(OrderStatus.PENDING)
                .orderLineItemsList(lineItems)
                .build();

        Order savedOrder = orderRepository.save(order);
        eventPublisher.publishEvent(toCreatedEvent(savedOrder));

        return OrderResponse.from(savedOrder);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long orderId) {
        if (orderId == null || orderId <= 0) {
            throw new IllegalArgumentException("Order ID must be a positive number");
        }

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));

        return OrderResponse.from(order);
    }

    private OrderLineItems mapToEntity(OrderLineItemsDto dto) {
        return OrderLineItems.builder()
                .productId(dto.productId())
                .price(dto.price())
                .quantity(dto.quantity())
                .build();
    }

    private OrderCreatedEvent toCreatedEvent(Order order) {
        List<OrderCreatedEvent.OrderItemEvent> items = order.getOrderLineItemsList().stream()
                .map(item -> new OrderCreatedEvent.OrderItemEvent(item.getProductId(), item.getQuantity()))
                .toList();

        return new OrderCreatedEvent(
                order.getId(),
                order.getOrderNumber(),
                items,
                Instant.now()
        );
    }
}
