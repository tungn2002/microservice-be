package com.lmtung.order_service.exception;

/**
 * Thrown when an order cannot be found by its identifier.
 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(String message) {
        super(message);
    }
}
