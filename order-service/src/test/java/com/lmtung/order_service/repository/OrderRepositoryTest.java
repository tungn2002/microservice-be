package com.lmtung.order_service.repository;

import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
import com.lmtung.order_service.model.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class OrderRepositoryTest {

    @Autowired
    private OrderRepository orderRepository;

    @Test
    void save_shouldCascadePersistOrderLineItemsWithPendingStatus() {
        Order order = Order.builder()
                .orderNumber(UUID.randomUUID().toString())
                .status(OrderStatus.PENDING)
                .orderLineItemsList(List.of(
                        OrderLineItems.builder()
                                .productId(1L)
                                .price(new BigDecimal("25.00"))
                                .quantity(3)
                                .build(),
                        OrderLineItems.builder()
                                .productId(2L)
                                .price(new BigDecimal("10.50"))
                                .quantity(1)
                                .build()
                ))
                .build();

        Order savedOrder = orderRepository.saveAndFlush(order);

        assertThat(savedOrder.getId()).isNotNull();
        assertThat(savedOrder.getOrderNumber()).isNotBlank();
        assertThat(savedOrder.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(savedOrder.getOrderLineItemsList()).hasSize(2);
        assertThat(savedOrder.getOrderLineItemsList())
                .allSatisfy(item -> {
                    assertThat(item.getId()).isNotNull();
                    assertThat(item.getProductId()).isNotNull();
                });
    }

    @Test
    void updateStatusIfCurrentEquals_shouldTransitionOnlyFromPending() {
        Order order = orderRepository.saveAndFlush(Order.builder()
                .orderNumber(UUID.randomUUID().toString())
                .status(OrderStatus.PENDING)
                .orderLineItemsList(List.of(
                        OrderLineItems.builder().productId(1L).price(new BigDecimal("25.00")).quantity(1).build()
                ))
                .build());

        int firstUpdate = orderRepository.updateStatusIfCurrentEquals(
                order.getId(), OrderStatus.PENDING, OrderStatus.CONFIRMED, null);
        int secondUpdate = orderRepository.updateStatusIfCurrentEquals(
                order.getId(), OrderStatus.PENDING, OrderStatus.CANCELLED, "Late cancel");

        Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(firstUpdate).isEqualTo(1);
        assertThat(secondUpdate).isEqualTo(0);
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(reloaded.getCancelReason()).isNull();
    }

    @Test
    void existsByOrderNumber_shouldReturnTrueOnlyWhenOrderExists() {
        String orderNumber = UUID.randomUUID().toString();
        orderRepository.saveAndFlush(Order.builder()
                .orderNumber(orderNumber)
                .status(OrderStatus.PENDING)
                .orderLineItemsList(List.of(
                        OrderLineItems.builder().productId(1L).price(new BigDecimal("25.00")).quantity(1).build()
                ))
                .build());

        assertThat(orderRepository.existsByOrderNumber(orderNumber)).isTrue();
        assertThat(orderRepository.existsByOrderNumber(UUID.randomUUID().toString())).isFalse();
    }
}
