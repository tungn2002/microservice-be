package com.lmtung.order_service.dto;

import com.lmtung.order_service.model.OrderLineItems;

import java.math.BigDecimal;

public record OrderLineItemsResponse(
        Long id,
        BigDecimal price,
        Integer quantity
) {

    public static OrderLineItemsResponse from(OrderLineItems item) {
        return new OrderLineItemsResponse(
                item.getId(),
                item.getPrice(),
                item.getQuantity()
        );
    }
}
