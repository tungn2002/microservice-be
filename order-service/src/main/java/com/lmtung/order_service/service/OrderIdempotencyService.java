package com.lmtung.order_service.service;

import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.exception.DuplicateOrderException;
import com.lmtung.order_service.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

/**
 * Enforces idempotent order placement outside the DB transaction using Redis SET NX
 * combined with the unique order_number constraint in MySQL.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderIdempotencyService {

    private static final String KEY_PREFIX = "idempotency:order:";

    private final StringRedisTemplate redisTemplate;
    private final OrderRepository orderRepository;
    private final OrderService orderService;

    @Value("${app.idempotency.enabled:true}")
    private boolean idempotencyEnabled = true;

    @Value("${app.idempotency.ttl-hours:24}")
    private long ttlHours = 24;

    public OrderResponse placeOrder(String idempotencyKey, OrderRequest orderRequest) {
        String normalizedUuid = validateAndNormalizeUuid(idempotencyKey);
        String redisKey = KEY_PREFIX + normalizedUuid;

        boolean acquiredRedisKey = acquireRedisLock(redisKey, normalizedUuid);

        if (orderRepository.existsByOrderNumber(normalizedUuid)) {
            throw duplicateException(normalizedUuid);
        }

        try {
            return orderService.placeOrder(orderRequest, normalizedUuid);
        } catch (DataIntegrityViolationException ex) {
            if (orderRepository.existsByOrderNumber(normalizedUuid)) {
                throw duplicateException(normalizedUuid);
            }
            releaseRedisKeySafely(redisKey, acquiredRedisKey);
            throw ex;
        } catch (RuntimeException ex) {
            releaseRedisKeySafely(redisKey, acquiredRedisKey);
            throw ex;
        }
    }

    private String validateAndNormalizeUuid(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key must not be blank");
        }
        try {
            return UUID.fromString(idempotencyKey.trim()).toString();
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Idempotency-Key must be a valid UUID");
        }
    }

    private boolean acquireRedisLock(String redisKey, String normalizedUuid) {
        if (!idempotencyEnabled) {
            return false;
        }
        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(redisKey, "1", Duration.ofHours(ttlHours));
            if (Boolean.FALSE.equals(acquired)) {
                throw duplicateException(normalizedUuid);
            }
            return Boolean.TRUE.equals(acquired);
        } catch (DuplicateOrderException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during idempotency check for key={}; falling back to DB unique constraint",
                    normalizedUuid, ex);
            return false;
        }
    }

    private void releaseRedisKeySafely(String redisKey, boolean acquiredRedisKey) {
        if (!acquiredRedisKey) {
            return;
        }
        try {
            redisTemplate.delete(redisKey);
        } catch (DataAccessException ex) {
            log.warn("Failed to release Redis idempotency key={}", redisKey, ex);
        }
    }

    private DuplicateOrderException duplicateException(String orderNumber) {
        return new DuplicateOrderException(
                "Đơn hàng với mã " + orderNumber + " đã được đặt trước đó rồi"
        );
    }
}
