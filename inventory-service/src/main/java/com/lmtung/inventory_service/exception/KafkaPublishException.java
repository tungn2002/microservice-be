package com.lmtung.inventory_service.exception;

/**
 * Signals a failure while synchronously publishing a Kafka integration event.
 */
public class KafkaPublishException extends RuntimeException {

    public KafkaPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
