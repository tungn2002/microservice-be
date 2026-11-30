package com.lmtung.order_service.dto;

import com.lmtung.order_service.model.Order;

import java.util.List;

public record OrderResponse(
        Long id,
        String orderNumber,
        List<OrderLineItemsResponse> orderLineItemsList
) {

    public static OrderResponse from(Order order) {
        List<OrderLineItemsResponse> items = order.getOrderLineItemsList() == null
                ? List.of()
                : order.getOrderLineItemsList().stream()
                .map(OrderLineItemsResponse::from)
                .toList();

        return new OrderResponse(
                order.getId(),
                order.getOrderNumber(),
                items
        );
    }
}
