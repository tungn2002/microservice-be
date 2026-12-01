package com.lmtung.order_service.dto;

/**
 * Wraps an order placement response together with its HTTP status and replay flag.
 */
public record IdempotentOrderResult(
        OrderResponse orderResponse,
        int httpStatus,
        boolean replayed
) {
}
