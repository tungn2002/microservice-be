package com.lmtung.order_service.exception;

/**
 * Thrown when a client retries or duplicates an order submission using an existing Idempotency-Key.
 */
public class DuplicateOrderException extends RuntimeException {

    public DuplicateOrderException(String message) {
        super(message);
    }
}
