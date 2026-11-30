package com.lmtung.order_service.repository;

import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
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
    void save_shouldCascadePersistOrderLineItems() {
        Order order = Order.builder()
                .orderNumber(UUID.randomUUID().toString())
                .orderLineItemsList(List.of(
                        OrderLineItems.builder()
                                .price(new BigDecimal("25.00"))
                                .quantity(3)
                                .build(),
                        OrderLineItems.builder()
                                .price(new BigDecimal("10.50"))
                                .quantity(1)
                                .build()
                ))
                .build();

        Order savedOrder = orderRepository.saveAndFlush(order);

        assertThat(savedOrder.getId()).isNotNull();
        assertThat(savedOrder.getOrderNumber()).isNotBlank();
        assertThat(savedOrder.getOrderLineItemsList()).hasSize(2);
        assertThat(savedOrder.getOrderLineItemsList())
                .allSatisfy(item -> assertThat(item.getId()).isNotNull());
    }
}
