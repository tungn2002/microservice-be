package com.lmtung.order_service.exception;

/**
 * Thrown when a concurrent request arrives while an earlier request with the same key is still executing.
 */
public class IdempotencyInProgressException extends RuntimeException {

    public IdempotencyInProgressException(String message) {
        super(message);
    }
}
