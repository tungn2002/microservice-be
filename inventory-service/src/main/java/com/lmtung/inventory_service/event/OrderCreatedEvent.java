package com.lmtung.inventory_service.event;

import java.time.Instant;
import java.util.List;

/**
 * Integration event consumed from order-service when a new order is created in PENDING status.
 */
public record OrderCreatedEvent(
        Long orderId,
        String orderNumber,
        List<OrderItemEvent> items,
        Instant createdAt
) {
    public record OrderItemEvent(
            Long productId,
            Integer quantity
    ) {
    }
}
