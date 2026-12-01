package com.lmtung.order_service.model;

/**
 * Lifecycle states of an order in the choreography saga.
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    CANCELLED
}
