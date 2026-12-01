package com.lmtung.order_service.service;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.model.ProcessedEvent;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.repository.ProcessedEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Applies inventory saga outcomes to orders using event-ID deduplication
 * and an atomic PENDING-only state transition.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderSagaService {

    private final OrderRepository orderRepository;
    private final ProcessedEventRepository processedEventRepository;

    @Transactional
    public void handleInventoryResult(OrderInventoryResultEvent event) {
        handleInventoryResult(event, null);
    }

    @Transactional
    public void handleInventoryResult(OrderInventoryResultEvent event, String eventId) {
        if (event == null || event.orderId() == null || event.status() == null) {
            throw new IllegalArgumentException("OrderInventoryResultEvent, orderId, and status must not be null");
        }
        if (event.status() == OrderStatus.PENDING) {
            throw new IllegalArgumentException("Inventory result status cannot transition order back to PENDING");
        }

        if (eventId != null && !eventId.isBlank() && processedEventRepository.existsById(eventId)) {
            log.info("Skipping duplicate OrderInventoryResultEvent eventId={} for orderId={}",
                    eventId, event.orderId());
            return;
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
        } else {
            orderRepository.findById(event.orderId()).ifPresentOrElse(
                    existing -> log.info("Order {} already in status {}; ignoring duplicate inventory result {}",
                            existing.getId(), existing.getStatus(), event.status()),
                    () -> log.warn("Order {} not found while applying inventory result {}",
                            event.orderId(), event.status())
            );
        }

        if (eventId != null && !eventId.isBlank()) {
            processedEventRepository.save(ProcessedEvent.builder()
                    .eventId(eventId)
                    .eventType("OrderInventoryResult")
                    .processedAt(Instant.now())
                    .build());
        }
    }
}
