package com.lmtung.order_service.service;

import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.model.ProcessedEvent;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.repository.ProcessedEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderSagaServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProcessedEventRepository processedEventRepository;

    @InjectMocks
    private OrderSagaService orderSagaService;

    @Test
    void handleInventoryResult_whenConfirmed_shouldUpdatePendingOrderWithoutCancelReason() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                10L, "ORD-10", OrderStatus.CONFIRMED, "ignored", Instant.now()
        );
        when(orderRepository.updateStatusIfCurrentEquals(10L, OrderStatus.PENDING, OrderStatus.CONFIRMED, null))
                .thenReturn(1);

        orderSagaService.handleInventoryResult(event);

        verify(orderRepository).updateStatusIfCurrentEquals(10L, OrderStatus.PENDING, OrderStatus.CONFIRMED, null);
        verify(orderRepository, never()).findById(10L);
    }

    @Test
    void handleInventoryResult_whenCancelled_shouldUpdatePendingOrderWithReason() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                11L, "ORD-11", OrderStatus.CANCELLED, "Insufficient stock", Instant.now()
        );
        when(orderRepository.updateStatusIfCurrentEquals(11L, OrderStatus.PENDING, OrderStatus.CANCELLED, "Insufficient stock"))
                .thenReturn(1);

        orderSagaService.handleInventoryResult(event);

        verify(orderRepository).updateStatusIfCurrentEquals(11L, OrderStatus.PENDING, OrderStatus.CANCELLED, "Insufficient stock");
        verify(orderRepository, never()).findById(11L);
    }

    @Test
    void handleInventoryResult_whenOrderAlreadyFinalized_shouldBeIdempotent() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                12L, "ORD-12", OrderStatus.CANCELLED, "Insufficient stock", Instant.now()
        );
        when(orderRepository.updateStatusIfCurrentEquals(12L, OrderStatus.PENDING, OrderStatus.CANCELLED, "Insufficient stock"))
                .thenReturn(0);
        when(orderRepository.findById(12L)).thenReturn(Optional.of(
                Order.builder().id(12L).orderNumber("ORD-12").status(OrderStatus.CONFIRMED).build()
        ));

        orderSagaService.handleInventoryResult(event);

        verify(orderRepository).findById(12L);
    }

    @Test
    void handleInventoryResult_whenStatusIsPending_shouldThrowIllegalArgumentException() {
        OrderInventoryResultEvent invalid = new OrderInventoryResultEvent(
                13L, "ORD-13", OrderStatus.PENDING, null, Instant.now()
        );

        assertThatThrownBy(() -> orderSagaService.handleInventoryResult(invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PENDING");

        verifyNoInteractions(orderRepository, processedEventRepository);
    }

    @Test
    void handleInventoryResult_whenEventIdAlreadyProcessed_shouldSkipUpdate() {
        OrderInventoryResultEvent event = new OrderInventoryResultEvent(
                14L, "ORD-14", OrderStatus.CONFIRMED, null, Instant.now()
        );
        when(processedEventRepository.existsById("evt-14")).thenReturn(true);

        orderSagaService.handleInventoryResult(event, "evt-14");

        verifyNoInteractions(orderRepository);
        verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
    }
}
