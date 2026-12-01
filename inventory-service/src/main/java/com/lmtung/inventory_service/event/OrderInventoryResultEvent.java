package com.lmtung.inventory_service.event;

import java.time.Instant;

/**
 * Integration event emitted to order-service after attempting stock deduction.
 */
public record OrderInventoryResultEvent(
        Long orderId,
        String orderNumber,
        OrderResultStatus status,
        String reason,
        Instant processedAt
) {
    public enum OrderResultStatus {
        CONFIRMED,
        CANCELLED
    }

    public static OrderInventoryResultEvent confirmed(OrderCreatedEvent event) {
        return new OrderInventoryResultEvent(
                event.orderId(),
                event.orderNumber(),
                OrderResultStatus.CONFIRMED,
                null,
                Instant.now()
        );
    }

    public static OrderInventoryResultEvent cancelled(OrderCreatedEvent event, String reason) {
        return new OrderInventoryResultEvent(
                event.orderId(),
                event.orderNumber(),
                OrderResultStatus.CANCELLED,
                reason,
                Instant.now()
        );
    }
}
