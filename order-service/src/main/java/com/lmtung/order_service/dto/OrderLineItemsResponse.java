package com.lmtung.order_service.dto;

import com.lmtung.order_service.model.OrderLineItems;

import java.math.BigDecimal;

public record OrderLineItemsResponse(
        Long id,
        Long productId,
        BigDecimal price,
        Integer quantity
) {

    public static OrderLineItemsResponse from(OrderLineItems item) {
        return new OrderLineItemsResponse(
                item.getId(),
                item.getProductId(),
                item.getPrice(),
                item.getQuantity()
        );
    }
}
