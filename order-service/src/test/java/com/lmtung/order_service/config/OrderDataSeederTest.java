package com.lmtung.order_service.config;

import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderDataSeederTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderDataSeeder seeder;

    @Test
    void run_whenDatabaseEmpty_shouldSeedInitialOrders() {
        when(orderRepository.count()).thenReturn(0L);

        seeder.run(new DefaultApplicationArguments());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Order>> captor = ArgumentCaptor.forClass(List.class);
        verify(orderRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(2);
        assertThat(captor.getValue())
                .extracting(Order::getStatus)
                .containsExactly(OrderStatus.CONFIRMED, OrderStatus.CANCELLED);
    }

    @Test
    void run_whenDatabaseAlreadyHasData_shouldSkipSeeding() {
        when(orderRepository.count()).thenReturn(2L);

        seeder.run(new DefaultApplicationArguments());

        verify(orderRepository, never()).saveAll(anyList());
    }
}
