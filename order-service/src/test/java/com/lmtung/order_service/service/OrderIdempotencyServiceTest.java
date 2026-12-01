package com.lmtung.order_service.service;

import com.lmtung.order_service.dto.IdempotentOrderResult;
import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.exception.DuplicateOrderException;
import com.lmtung.order_service.exception.IdempotencyInProgressException;
import com.lmtung.order_service.exception.IdempotencyPayloadMismatchException;
import com.lmtung.order_service.model.IdempotencyRecord;
import com.lmtung.order_service.model.IdempotencyStatus;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.IdempotencyRecordRepository;
import com.lmtung.order_service.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderIdempotencyServiceTest {

    private static final String VALID_UUID = "11111111-1111-4111-8111-111111111111";
    private static final String CACHE_KEY = "idempotency:order:" + VALID_UUID;
    private static final String LOCK_KEY = "idempotency:lock:" + VALID_UUID;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderService orderService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private OrderIdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        idempotencyService = new OrderIdempotencyService(
                redisTemplate, idempotencyRecordRepository, orderRepository, orderService, objectMapper
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void placeOrder_whenFirstRequest_shouldCreateOrderCacheAndReleaseOwnedLockViaLua() {
        OrderRequest request = sampleRequest("99.00", 1);
        OrderResponse expected = new OrderResponse(1L, VALID_UUID, OrderStatus.PENDING, null, List.of());
        IdempotentOrderResult createdResult = new IdempotentOrderResult(expected, 201, false);

        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(true);
        when(orderService.placeOrderIdempotent(eq(request), eq(VALID_UUID), anyString(), any(Instant.class)))
                .thenReturn(createdResult);

        IdempotentOrderResult actual = idempotencyService.placeOrder("  " + VALID_UUID.toUpperCase() + " ", request);

        assertThat(actual).isEqualTo(createdResult);
        verify(valueOperations).set(eq(CACHE_KEY), anyString(), eq(Duration.ofHours(24)));

        ArgumentCaptor<String> lockTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).setIfAbsent(eq(LOCK_KEY), lockTokenCaptor.capture(), eq(Duration.ofSeconds(30)));
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(LOCK_KEY)), eq(lockTokenCaptor.getValue()));
    }

    @Test
    void placeOrder_whenSameKeyAndSamePayloadInDb_shouldReplayOrderResponse() {
        OrderRequest firstRequest = sampleRequest("99.00", 1);
        OrderRequest retryRequest = sampleRequest("99.0", 1); // equivalent canonical price
        OrderResponse expected = new OrderResponse(10L, VALID_UUID, OrderStatus.PENDING, null, List.of());

        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(true);
        when(orderService.placeOrderIdempotent(eq(firstRequest), eq(VALID_UUID), anyString(), any(Instant.class)))
                .thenAnswer(inv -> {
                    String hash = inv.getArgument(2);
                    IdempotencyRecord stored = IdempotencyRecord.builder()
                            .idempotencyKey(VALID_UUID)
                            .requestHash(hash)
                            .status(IdempotencyStatus.COMPLETED)
                            .orderId(10L)
                            .responseStatus(201)
                            .responseBody(objectMapper.writeValueAsString(expected))
                            .createdAt(Instant.now())
                            .updatedAt(Instant.now())
                            .expiresAt(Instant.now().plusSeconds(3600))
                            .build();
                    when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.of(stored));
                    return new IdempotentOrderResult(expected, 201, false);
                });

        idempotencyService.placeOrder(VALID_UUID, firstRequest);
        IdempotentOrderResult replay = idempotencyService.placeOrder(VALID_UUID, retryRequest);

        assertThat(replay.httpStatus()).isEqualTo(200);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.orderResponse()).isEqualTo(expected);
    }

    @Test
    void placeOrder_whenSameKeyButDifferentPayload_shouldThrowMismatchException() {
        OrderRequest firstRequest = sampleRequest("99.00", 1);
        OrderRequest differentRequest = sampleRequest("99.00", 2);
        OrderResponse expected = new OrderResponse(10L, VALID_UUID, OrderStatus.PENDING, null, List.of());

        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(true);
        when(orderService.placeOrderIdempotent(eq(firstRequest), eq(VALID_UUID), anyString(), any(Instant.class)))
                .thenAnswer(inv -> {
                    String hash = inv.getArgument(2);
                    IdempotencyRecord stored = IdempotencyRecord.builder()
                            .idempotencyKey(VALID_UUID)
                            .requestHash(hash)
                            .status(IdempotencyStatus.COMPLETED)
                            .orderId(10L)
                            .responseStatus(201)
                            .responseBody(objectMapper.writeValueAsString(expected))
                            .createdAt(Instant.now())
                            .updatedAt(Instant.now())
                            .expiresAt(Instant.now().plusSeconds(3600))
                            .build();
                    when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.of(stored));
                    return new IdempotentOrderResult(expected, 201, false);
                });

        idempotencyService.placeOrder(VALID_UUID, firstRequest);

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, differentRequest))
                .isInstanceOf(IdempotencyPayloadMismatchException.class)
                .hasMessageContaining(VALID_UUID);
    }

    @Test
    void placeOrder_whenRecordInProgress_shouldThrowInProgressException() {
        OrderRequest request = sampleRequest("99.00", 1);
        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(false);

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, request))
                .isInstanceOf(IdempotencyInProgressException.class)
                .hasMessageContaining(VALID_UUID);

        verifyNoInteractions(orderService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void placeOrder_whenConcurrentInsertThrowsUniqueViolation_shouldReplayFromDb() {
        OrderRequest request = sampleRequest("99.00", 1);
        OrderResponse expected = new OrderResponse(7L, VALID_UUID, OrderStatus.PENDING, null, List.of());

        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(true);
        when(orderService.placeOrderIdempotent(eq(request), eq(VALID_UUID), anyString(), any(Instant.class)))
                .thenAnswer(inv -> {
                    String hash = inv.getArgument(2);
                    IdempotencyRecord stored = IdempotencyRecord.builder()
                            .idempotencyKey(VALID_UUID)
                            .requestHash(hash)
                            .status(IdempotencyStatus.COMPLETED)
                            .orderId(7L)
                            .responseStatus(201)
                            .responseBody(objectMapper.writeValueAsString(expected))
                            .createdAt(Instant.now())
                            .updatedAt(Instant.now())
                            .expiresAt(Instant.now().plusSeconds(3600))
                            .build();
                    when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.of(stored));
                    throw new DataIntegrityViolationException("Duplicate PK");
                });
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());

        IdempotentOrderResult result = idempotencyService.placeOrder(VALID_UUID, request);

        assertThat(result.httpStatus()).isEqualTo(200);
        assertThat(result.replayed()).isTrue();
        assertThat(result.orderResponse()).isEqualTo(expected);
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(LOCK_KEY)), anyString());
    }

    @Test
    void placeOrder_whenRedisUnavailable_shouldFallbackToMySqlIdempotencyRecords() {
        OrderRequest request = sampleRequest("99.00", 1);
        OrderResponse expected = new OrderResponse(2L, VALID_UUID, OrderStatus.PENDING, null, List.of());
        IdempotentOrderResult createdResult = new IdempotentOrderResult(expected, 201, false);

        when(valueOperations.get(CACHE_KEY)).thenThrow(new RedisConnectionFailureException("Redis down"));
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        when(orderService.placeOrderIdempotent(eq(request), eq(VALID_UUID), anyString(), any(Instant.class)))
                .thenReturn(createdResult);

        IdempotentOrderResult actual = idempotencyService.placeOrder(VALID_UUID, request);

        assertThat(actual).isEqualTo(createdResult);
        verify(orderService).placeOrderIdempotent(eq(request), eq(VALID_UUID), anyString(), any(Instant.class));
    }

    @Test
    void placeOrder_whenIdempotencyKeyInvalidUuid_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> idempotencyService.placeOrder("not-a-uuid", sampleRequest("99.00", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid UUID");

        verifyNoInteractions(redisTemplate, idempotencyRecordRepository, orderRepository, orderService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void placeOrder_whenIdempotencyRecordPurgedButOrderExists_shouldThrowDuplicateOrderException() {
        OrderRequest request = sampleRequest("99.00", 1);

        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(idempotencyRecordRepository.findById(VALID_UUID)).thenReturn(Optional.empty());
        when(valueOperations.setIfAbsent(eq(LOCK_KEY), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(true);
        when(orderService.placeOrderIdempotent(eq(request), eq(VALID_UUID), anyString(), any(Instant.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate order_number"));
        when(orderRepository.existsByOrderNumber(VALID_UUID)).thenReturn(true);

        assertThatThrownBy(() -> idempotencyService.placeOrder(VALID_UUID, request))
                .isInstanceOf(DuplicateOrderException.class)
                .hasMessageContaining(VALID_UUID);
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(LOCK_KEY)), anyString());
    }

    private OrderRequest sampleRequest(String price, int quantity) {
        return new OrderRequest(List.of(
                new OrderLineItemsDto(1L, new BigDecimal(price), quantity)
        ));
    }
}
