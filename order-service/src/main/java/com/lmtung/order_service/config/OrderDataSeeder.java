package com.lmtung.order_service.config;

import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Seeds sample historical orders on startup only when the orders table is empty.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class OrderDataSeeder implements ApplicationRunner {

    private final OrderRepository orderRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        long existingCount = orderRepository.count();
        if (existingCount > 0) {
            log.info("Skipping order-service DB seed: {} existing record(s) found", existingCount);
            return;
        }

        List<Order> orders = List.of(
                Order.builder()
                        .orderNumber("ORD-SEED-001")
                        .status(OrderStatus.CONFIRMED)
                        .orderLineItemsList(List.of(
                                OrderLineItems.builder()
                                        .productId(1L)
                                        .price(new BigDecimal("999.00"))
                                        .quantity(1)
                                        .build()
                        ))
                        .build(),
                Order.builder()
                        .orderNumber("ORD-SEED-002")
                        .status(OrderStatus.CANCELLED)
                        .cancelReason("Insufficient stock for productId: 5, available: 0, requested: 1")
                        .orderLineItemsList(List.of(
                                OrderLineItems.builder()
                                        .productId(5L)
                                        .price(new BigDecimal("399.00"))
                                        .quantity(1)
                                        .build()
                        ))
                        .build()
        );

        orderRepository.saveAll(orders);
        log.info("Seeded {} initial orders into order_service DB", orders.size());
    }
}
