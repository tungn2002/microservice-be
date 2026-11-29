package com.lmtung.order_service.service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
import com.lmtung.order_service.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;

    @Transactional
    public OrderResponse placeOrder(OrderRequest orderRequest) {
        if (orderRequest == null) {
            throw new IllegalArgumentException("OrderRequest must not be null");
        }
        if (orderRequest.orderLineItemsDtoList() == null || orderRequest.orderLineItemsDtoList().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one item");
        }

        List<OrderLineItems> lineItems = orderRequest.orderLineItemsDtoList().stream()
                .map(this::mapToEntity)
                .toList();

        Order order = Order.builder()
                .orderNumber(UUID.randomUUID().toString())
                .orderLineItemsList(lineItems)
                .build();

        Order savedOrder = orderRepository.save(order);
        return OrderResponse.from(savedOrder);
    }

    private OrderLineItems mapToEntity(OrderLineItemsDto dto) {
        return OrderLineItems.builder()
                .price(dto.price())
                .quantity(dto.quantity())
                .build();
    }
}
