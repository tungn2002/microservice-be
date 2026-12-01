package com.lmtung.order_service.event;

import com.lmtung.order_service.model.OrderStatus;

import java.time.Instant;

/**
 * Integration event emitted by inventory-service after attempting stock deduction for an order.
 */
public record OrderInventoryResultEvent(
        Long orderId,
        String orderNumber,
        OrderStatus status,
        String reason,
        Instant processedAt
) {
}
