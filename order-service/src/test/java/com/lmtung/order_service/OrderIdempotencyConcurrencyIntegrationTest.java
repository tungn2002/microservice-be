package com.lmtung.order_service;

import com.lmtung.order_service.dto.IdempotentOrderResult;
import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.exception.IdempotencyInProgressException;
import com.lmtung.order_service.exception.IdempotencyPayloadMismatchException;
import com.lmtung.order_service.model.IdempotencyRecord;
import com.lmtung.order_service.model.IdempotencyStatus;
import com.lmtung.order_service.repository.IdempotencyRecordRepository;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.repository.OutboxEventRepository;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class OrderIdempotencyConcurrencyIntegrationTest {

    @Autowired
    private OrderIdempotencyService orderIdempotencyService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Test
    void placeOrder_whenConcurrentRequestsShareSameUuid_shouldCreateExactlyOneOrderAndReplayOthers() throws Exception {
        String sharedUuid = UUID.randomUUID().toString();
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(1L, new BigDecimal("99.00"), 1)
        ));

        int threadCount = 5;
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger();
        AtomicInteger replayedCount = new AtomicInteger();
        AtomicInteger inProgressCount = new AtomicInteger();
        AtomicReference<Long> createdOrderId = new AtomicReference<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                Callable<Void> task = () -> {
                    readyLatch.countDown();
                    startLatch.await();
                    try {
                        IdempotentOrderResult result = orderIdempotencyService.placeOrder(sharedUuid, request);
                        assertThat(result.orderResponse().orderNumber()).isEqualTo(sharedUuid);
                        if (result.replayed()) {
                            assertThat(result.httpStatus()).isEqualTo(200);
                            replayedCount.incrementAndGet();
                        } else {
                            assertThat(result.httpStatus()).isEqualTo(201);
                            createdOrderId.set(result.orderResponse().id());
                            createdCount.incrementAndGet();
                        }
                    } catch (IdempotencyInProgressException ex) {
                        inProgressCount.incrementAndGet();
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

        assertThat(createdCount.get()).isEqualTo(1);
        assertThat(replayedCount.get() + inProgressCount.get()).isEqualTo(threadCount - 1);
        assertThat(orderRepository.existsByOrderNumber(sharedUuid)).isTrue();

        IdempotencyRecord record = idempotencyRecordRepository.findById(sharedUuid).orElseThrow();
        assertThat(record.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);
        assertThat(record.getOrderId()).isEqualTo(createdOrderId.get());

        long outboxForOrder = outboxEventRepository.findAll().stream()
                .filter(e -> String.valueOf(createdOrderId.get()).equals(e.getAggregateId()))
                .count();
        assertThat(outboxForOrder).isEqualTo(1);
    }

    @Test
    void placeOrder_whenRetriedWithSameOrDifferentPayload_shouldReplayOrRejectWithMismatch() {
        String uuid = UUID.randomUUID().toString();
        OrderRequest initialRequest = new OrderRequest(List.of(
                new OrderLineItemsDto(2L, new BigDecimal("50.00"), 1)
        ));
        OrderRequest sameRequest = new OrderRequest(List.of(
                new OrderLineItemsDto(2L, new BigDecimal("50.0"), 1)
        ));
        OrderRequest modifiedRequest = new OrderRequest(List.of(
                new OrderLineItemsDto(2L, new BigDecimal("50.00"), 3)
        ));

        IdempotentOrderResult first = orderIdempotencyService.placeOrder(uuid, initialRequest);
        IdempotentOrderResult replay = orderIdempotencyService.placeOrder(uuid, sameRequest);

        assertThat(first.httpStatus()).isEqualTo(201);
        assertThat(first.replayed()).isFalse();
        assertThat(replay.httpStatus()).isEqualTo(200);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.orderResponse()).isEqualTo(first.orderResponse());

        assertThatThrownBy(() -> orderIdempotencyService.placeOrder(uuid, modifiedRequest))
                .isInstanceOf(IdempotencyPayloadMismatchException.class);
    }
}
