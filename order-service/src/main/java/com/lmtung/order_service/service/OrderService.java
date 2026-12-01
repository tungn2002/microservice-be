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
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final ObjectMapper objectMapper;
    private final TraceparentProvider traceparentProvider;

    @Value("${app.kafka.topics.order-created:order-created-events}")
    private String orderCreatedTopic = "order-created-events";

    @Transactional
    public OrderResponse placeOrder(OrderRequest orderRequest, String orderNumber) {
        validateOrderInput(orderRequest, orderNumber);

        Order savedOrder = persistOrderAndOutbox(orderRequest, orderNumber);
        return OrderResponse.from(savedOrder);
    }

    @Transactional
    public IdempotentOrderResult placeOrderIdempotent(
            OrderRequest orderRequest,
            String idempotencyKey,
            String requestHash,
            Instant expiresAt
    ) {
        validateOrderInput(orderRequest, idempotencyKey);
        if (requestHash == null || requestHash.isBlank()) {
            throw new IllegalArgumentException("Request hash must not be blank");
        }

        Instant now = Instant.now();
        IdempotencyRecord record = IdempotencyRecord.builder()
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .status(IdempotencyStatus.IN_PROGRESS)
                .createdAt(now)
                .updatedAt(now)
                .expiresAt(expiresAt)
                .build();
        idempotencyRecordRepository.saveAndFlush(record);

        Order savedOrder = persistOrderAndOutbox(orderRequest, idempotencyKey);
        OrderResponse response = OrderResponse.from(savedOrder);

        record.setStatus(IdempotencyStatus.COMPLETED);
        record.setOrderId(savedOrder.getId());
        record.setResponseStatus(HttpStatus.CREATED.value());
        record.setResponseBody(objectMapper.writeValueAsString(response));
        record.setUpdatedAt(Instant.now());
        idempotencyRecordRepository.save(record);

        return new IdempotentOrderResult(response, HttpStatus.CREATED.value(), false);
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

    private void validateOrderInput(OrderRequest orderRequest, String orderNumber) {
        if (orderRequest == null) {
            throw new IllegalArgumentException("OrderRequest must not be null");
        }
        if (orderRequest.orderLineItemsDtoList() == null || orderRequest.orderLineItemsDtoList().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one item");
        }
        if (orderNumber == null || orderNumber.isBlank()) {
            throw new IllegalArgumentException("Order number must not be blank");
        }
    }

    private Order persistOrderAndOutbox(OrderRequest orderRequest, String orderNumber) {
        List<OrderLineItems> lineItems = orderRequest.orderLineItemsDtoList().stream()
                .map(this::mapToEntity)
                .toList();

        Order order = Order.builder()
                .orderNumber(orderNumber)
                .status(OrderStatus.PENDING)
                .orderLineItemsList(lineItems)
                .build();

        Order savedOrder = orderRepository.save(order);
        OrderCreatedEvent event = toCreatedEvent(savedOrder);

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .id(UUID.randomUUID().toString())
                .aggregateType("Order")
                .aggregateId(String.valueOf(savedOrder.getId()))
                .eventType("OrderCreated")
                .routeTopic(orderCreatedTopic)
                .payload(objectMapper.writeValueAsString(event))
                .traceparent(traceparentProvider.currentTraceparent())
                .createdAt(Instant.now())
                .build();
        outboxEventRepository.save(outboxEvent);

        return savedOrder;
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
