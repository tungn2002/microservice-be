package com.lmtung.order_service.kafka;

import com.lmtung.order_service.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Forwards OrderCreatedEvent to Kafka only after the order creation DB transaction commits.
 */
@Component
@RequiredArgsConstructor
public class OrderCreatedEventListener {

    private final OrderKafkaProducer orderKafkaProducer;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleOrderCreated(OrderCreatedEvent event) {
        orderKafkaProducer.sendOrderCreated(event);
    }
}
