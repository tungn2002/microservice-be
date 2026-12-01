package com.lmtung.order_service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.exception.DuplicateOrderException;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.service.OrderIdempotencyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class OrderIdempotencyConcurrencyIntegrationTest {

    @Autowired
    private OrderIdempotencyService orderIdempotencyService;

    @Autowired
    private OrderRepository orderRepository;

    @Test
    void placeOrder_whenConcurrentRequestsShareSameUuid_shouldCreateExactlyOneOrder() throws Exception {
        String sharedUuid = UUID.randomUUID().toString();
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(1L, new BigDecimal("99.00"), 1)
        ));

        int threadCount = 5;
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger duplicateCount = new AtomicInteger();

        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                Callable<Void> task = () -> {
                    readyLatch.countDown();
                    startLatch.await();
                    try {
                        OrderResponse response = orderIdempotencyService.placeOrder(sharedUuid, request);
                        assertThat(response.orderNumber()).isEqualTo(sharedUuid);
                        successCount.incrementAndGet();
                    } catch (DuplicateOrderException ex) {
                        duplicateCount.incrementAndGet();
                    }
                    return null;
                };
                futures.add(executor.submit(task));
            }

            readyLatch.await();
            startLatch.countDown();
            for (Future<Void> future : futures) {
                future.get();
            }
        }

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(duplicateCount.get()).isEqualTo(threadCount - 1);
        assertThat(orderRepository.existsByOrderNumber(sharedUuid)).isTrue();
    }
}
