package com.lmtung.order_service.service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.exception.DuplicateOrderException;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderIdempotencyServiceTest {

    private static final String VALID_UUID = "11111111-1111-4111-8111-111111111111";
    private static final String REDIS_KEY = "idempotency:order:" + VALID_UUID;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderService orderService;

    private OrderIdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        idempotencyService = new OrderIdempotencyService(redisTemplate, orderRepository, orderService);
    }

    @Test
    void placeOrder_whenFirstRequest_shouldAcquireRedisAndDelegateToOrderService() {
        OrderRequest request = sampleRequest();
        OrderResponse expected = new OrderResponse(1L, VALID_UUID, OrderStatus.PENDING, null, List.of());

        when(valueOperations.setIfAbsent(REDIS_KEY, "1", Duration.ofHours(24))).thenReturn(true);
        when(orderRepository.existsByOrderNumber(VALID_UUID)).thenReturn(false);
        when(orderService.placeOrder(request, VALID_UUID)).thenReturn(expected);

        OrderResponse actual = idempotencyService.placeOrder("  " + VALID_UUID.toUpperCase() + " ", request);

        assertThat(actual).isEqualTo(expected);
        verify(valueOperations).setIfAbsent(REDIS_KEY, "1", Duration.ofHours(24));
        verify(orderService).placeOrder(request, VALID_UUID);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void placeOrder_whenRedisKeyAlreadyExists_shouldThrowDuplicateOrderException() {
        OrderRequest request = sampleRequest();
        when(valueOperations.setIfAbsent(REDIS_KEY, "1", Duration.ofHours(24))).thenReturn(false);

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, request))
                .isInstanceOf(DuplicateOrderException.class)
                .hasMessageContaining(VALID_UUID);

        verifyNoInteractions(orderRepository, orderService);
    }

    @Test
    void placeOrder_whenRedisMissesButDbAlreadyHasOrderNumber_shouldThrowDuplicateOrderException() {
        OrderRequest request = sampleRequest();
        when(valueOperations.setIfAbsent(REDIS_KEY, "1", Duration.ofHours(24))).thenReturn(true);
        when(orderRepository.existsByOrderNumber(VALID_UUID)).thenReturn(true);

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, request))
                .isInstanceOf(DuplicateOrderException.class)
                .hasMessageContaining(VALID_UUID);

        verifyNoInteractions(orderService);
    }

    @Test
    void placeOrder_whenDbThrowsUniqueViolation_shouldThrowDuplicateOrderException() {
        OrderRequest request = sampleRequest();
        when(valueOperations.setIfAbsent(REDIS_KEY, "1", Duration.ofHours(24))).thenReturn(true);
        when(orderRepository.existsByOrderNumber(VALID_UUID)).thenReturn(false, true);
        when(orderService.placeOrder(request, VALID_UUID))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry"));

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, request))
                .isInstanceOf(DuplicateOrderException.class)
                .hasMessageContaining(VALID_UUID);

        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void placeOrder_whenOrderServiceFailsBeforeSaving_shouldReleaseRedisKeyForRetry() {
        OrderRequest request = sampleRequest();
        when(valueOperations.setIfAbsent(REDIS_KEY, "1", Duration.ofHours(24))).thenReturn(true);
        when(orderRepository.existsByOrderNumber(VALID_UUID)).thenReturn(false);
        when(orderService.placeOrder(request, VALID_UUID))
                .thenThrow(new IllegalArgumentException("Order must contain at least one item"));

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, request))
                .isInstanceOf(IllegalArgumentException.class);

        verify(redisTemplate).delete(REDIS_KEY);
    }

    @Test
    void placeOrder_whenRedisUnavailable_shouldFallbackToDbUniqueConstraint() {
        OrderRequest request = sampleRequest();
        OrderResponse expected = new OrderResponse(2L, VALID_UUID, OrderStatus.PENDING, null, List.of());

        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        when(orderRepository.existsByOrderNumber(VALID_UUID)).thenReturn(false);
        when(orderService.placeOrder(request, VALID_UUID)).thenReturn(expected);

        OrderResponse actual = idempotencyService.placeOrder(VALID_UUID, request);

        assertThat(actual).isEqualTo(expected);
        verify(orderService).placeOrder(request, VALID_UUID);
    }

    @Test
    void placeOrder_whenIdempotencyKeyInvalidUuid_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> idempotencyService.placeOrder("not-a-uuid", sampleRequest()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid UUID");

        verifyNoInteractions(redisTemplate, orderRepository, orderService);
    }

    private OrderRequest sampleRequest() {
        return new OrderRequest(List.of(
                new OrderLineItemsDto(1L, new BigDecimal("99.00"), 1)
        ));
    }
}
