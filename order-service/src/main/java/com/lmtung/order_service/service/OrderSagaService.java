package com.lmtung.order_service.service;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies inventory saga outcomes to orders using an atomic PENDING-only state transition.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderSagaService {

    private final OrderRepository orderRepository;

    @Transactional
    public void handleInventoryResult(OrderInventoryResultEvent event) {
        if (event == null || event.orderId() == null || event.status() == null) {
            throw new IllegalArgumentException("OrderInventoryResultEvent, orderId, and status must not be null");
        }
        if (event.status() == OrderStatus.PENDING) {
            throw new IllegalArgumentException("Inventory result status cannot transition order back to PENDING");
        }

        String cancelReason = event.status() == OrderStatus.CANCELLED ? event.reason() : null;
        int updatedRows = orderRepository.updateStatusIfCurrentEquals(
                event.orderId(),
                OrderStatus.PENDING,
                event.status(),
                cancelReason
        );

        if (updatedRows > 0) {
            log.info("Updated orderId={} status from PENDING to {}", event.orderId(), event.status());
            return;
        }

        orderRepository.findById(event.orderId()).ifPresentOrElse(
                existing -> log.info("Order {} already in status {}; ignoring duplicate inventory result {}",
                        existing.getId(), existing.getStatus(), event.status()),
                () -> log.warn("Order {} not found while applying inventory result {}",
                        event.orderId(), event.status())
        );
    }
}
