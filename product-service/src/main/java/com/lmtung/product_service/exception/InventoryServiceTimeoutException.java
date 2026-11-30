package com.lmtung.product_service.exception;

public class InventoryServiceTimeoutException extends RuntimeException {

    public InventoryServiceTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
