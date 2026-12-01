package com.lmtung.order_service.event;

import java.time.Instant;
import java.util.List;

/**
 * Domain/integration event published after an order is persisted in PENDING status.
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
