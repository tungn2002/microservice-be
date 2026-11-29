package com.lmtung.order_service.service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderLineItems;
import com.lmtung.order_service.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderService orderService;

    @Test
    void placeOrder_shouldGenerateOrderNumberAndSaveOrderWithLineItems() {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(new BigDecimal("120.00"), 2),
                new OrderLineItemsDto(new BigDecimal("49.50"), 1)
        ));

        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(1L);
            List<OrderLineItems> items = order.getOrderLineItemsList();
            for (int i = 0; i < items.size(); i++) {
                items.get(i).setId((long) (i + 1));
            }
            return order;
        });

        OrderResponse response = orderService.placeOrder(request);

        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(orderCaptor.capture());

        Order savedArgument = orderCaptor.getValue();
        assertThat(savedArgument.getOrderNumber()).isNotBlank();
        assertThat(savedArgument.getOrderLineItemsList()).hasSize(2);
        assertThat(savedArgument.getOrderLineItemsList().get(0).getPrice()).isEqualByComparingTo("120.00");
        assertThat(savedArgument.getOrderLineItemsList().get(0).getQuantity()).isEqualTo(2);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.orderNumber()).isEqualTo(savedArgument.getOrderNumber());
        assertThat(response.orderLineItemsList()).hasSize(2);
        assertThat(response.orderLineItemsList().get(1).price()).isEqualByComparingTo("49.50");
        assertThat(response.orderLineItemsList().get(1).quantity()).isEqualTo(1);
    }

    @Test
    void placeOrder_whenRequestIsNull_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> orderService.placeOrder(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be null");

        verifyNoInteractions(orderRepository);
    }

    @Test
    void placeOrder_whenLineItemsEmpty_shouldThrowIllegalArgumentException() {
        OrderRequest emptyRequest = new OrderRequest(List.of());

        assertThatThrownBy(() -> orderService.placeOrder(emptyRequest))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one item");

        verifyNoInteractions(orderRepository);
    }
}
