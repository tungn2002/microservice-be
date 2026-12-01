package com.lmtung.order_service.exception;

/**
 * Thrown when a client reuses an Idempotency-Key with a different request payload.
 */
public class IdempotencyPayloadMismatchException extends RuntimeException {

    public IdempotencyPayloadMismatchException(String message) {
        super(message);
    }
}
