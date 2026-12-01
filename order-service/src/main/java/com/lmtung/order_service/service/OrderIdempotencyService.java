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
import com.lmtung.order_service.repository.IdempotencyRecordRepository;
import com.lmtung.order_service.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Enforces idempotent order placement using Redis fast-path cache/lock backed by
 * transactional MySQL idempotency_records for exact response replay and payload validation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderIdempotencyService {

    private static final String CACHE_KEY_PREFIX = "idempotency:order:";
    private static final String LOCK_KEY_PREFIX = "idempotency:lock:";
    private static final Duration IN_FLIGHT_LOCK_TTL = Duration.ofSeconds(30);
    private static final RedisScript<Long> RELEASE_LOCK_SCRIPT = RedisScript.of(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final ObjectMapper objectMapper;

    @Value("${app.idempotency.enabled:true}")
    private boolean idempotencyEnabled = true;

    @Value("${app.idempotency.ttl-hours:24}")
    private long ttlHours = 24;

    public IdempotentOrderResult placeOrder(String idempotencyKey, OrderRequest orderRequest) {
        String normalizedUuid = validateAndNormalizeUuid(idempotencyKey);
        if (orderRequest == null || orderRequest.orderLineItemsDtoList() == null
                || orderRequest.orderLineItemsDtoList().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one item");
        }

        String requestHash = computeRequestHash(orderRequest);

        IdempotentOrderResult redisReplay = checkRedisCache(normalizedUuid, requestHash);
        if (redisReplay != null) {
            return redisReplay;
        }

        Optional<IdempotencyRecord> existing = idempotencyRecordRepository.findById(normalizedUuid);
        if (existing.isPresent()) {
            return resolveExistingRecord(existing.get(), requestHash);
        }

        String lockKey = LOCK_KEY_PREFIX + normalizedUuid;
        LockAttempt lockAttempt = acquireRedisLock(lockKey, normalizedUuid, requestHash);
        if (lockAttempt.replay() != null) {
            return lockAttempt.replay();
        }

        try {
            Duration ttl = Duration.ofHours(ttlHours);
            Instant expiresAt = Instant.now().plus(ttl);
            IdempotentOrderResult result = orderService.placeOrderIdempotent(
                    orderRequest, normalizedUuid, requestHash, expiresAt
            );
            cacheCompletedResultSafely(normalizedUuid, requestHash, result.orderResponse(), ttl);
            return result;
        } catch (DataIntegrityViolationException ex) {
            Optional<IdempotencyRecord> racedRecord = idempotencyRecordRepository.findById(normalizedUuid);
            if (racedRecord.isPresent()) {
                return resolveExistingRecord(racedRecord.get(), requestHash);
            }
            if (orderRepository.existsByOrderNumber(normalizedUuid)) {
                throw new DuplicateOrderException(
                        "Đơn hàng với mã " + normalizedUuid + " đã được đặt trước đó rồi"
                );
            }
            throw ex;
        } finally {
            releaseRedisLockSafely(lockKey, lockAttempt.lockToken());
        }
    }

    private IdempotentOrderResult checkRedisCache(String normalizedUuid, String requestHash) {
        if (!idempotencyEnabled) {
            return null;
        }
        try {
            String cachedJson = redisTemplate.opsForValue().get(CACHE_KEY_PREFIX + normalizedUuid);
            if (cachedJson == null || cachedJson.isBlank()) {
                return null;
            }
            CachedIdempotencyEntry entry = objectMapper.readValue(cachedJson, CachedIdempotencyEntry.class);
            if (!requestHash.equals(entry.requestHash())) {
                throw payloadMismatchException(normalizedUuid);
            }
            OrderResponse response = objectMapper.readValue(entry.responseBody(), OrderResponse.class);
            return new IdempotentOrderResult(response, HttpStatus.OK.value(), true);
        } catch (IdempotencyPayloadMismatchException ex) {
            throw ex;
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Redis cache read failed for idempotencyKey={}; falling back to MySQL", normalizedUuid, ex);
            return null;
        }
    }

    private LockAttempt acquireRedisLock(String lockKey, String normalizedUuid, String requestHash) {
        if (!idempotencyEnabled) {
            return new LockAttempt(null, null);
        }
        String lockToken = UUID.randomUUID().toString();
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, lockToken, IN_FLIGHT_LOCK_TTL);
            if (Boolean.FALSE.equals(acquired)) {
                IdempotentOrderResult cached = checkRedisCache(normalizedUuid, requestHash);
                if (cached != null) {
                    return new LockAttempt(null, cached);
                }
                Optional<IdempotencyRecord> dbRecord = idempotencyRecordRepository.findById(normalizedUuid);
                if (dbRecord.isPresent()) {
                    return new LockAttempt(null, resolveExistingRecord(dbRecord.get(), requestHash));
                }
                throw inProgressException(normalizedUuid);
            }
            return new LockAttempt(Boolean.TRUE.equals(acquired) ? lockToken : null, null);
        } catch (IdempotencyPayloadMismatchException | IdempotencyInProgressException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during lock acquisition for key={}; relying on DB idempotency_records",
                    normalizedUuid, ex);
            return new LockAttempt(null, null);
        }
    }

    private IdempotentOrderResult resolveExistingRecord(IdempotencyRecord record, String requestHash) {
        if (!requestHash.equals(record.getRequestHash())) {
            throw payloadMismatchException(record.getIdempotencyKey());
        }
        if (record.getStatus() == IdempotencyStatus.IN_PROGRESS || record.getResponseBody() == null) {
            throw inProgressException(record.getIdempotencyKey());
        }
        OrderResponse response = objectMapper.readValue(record.getResponseBody(), OrderResponse.class);
        if (record.getExpiresAt() != null) {
            Duration remainingTtl = Duration.between(Instant.now(), record.getExpiresAt());
            if (remainingTtl.isPositive()) {
                cacheCompletedResultSafely(record.getIdempotencyKey(), requestHash, response, remainingTtl);
            }
        }
        return new IdempotentOrderResult(response, HttpStatus.OK.value(), true);
    }

    private void cacheCompletedResultSafely(
            String normalizedUuid,
            String requestHash,
            OrderResponse response,
            Duration ttl
    ) {
        if (!idempotencyEnabled || response == null || ttl == null || !ttl.isPositive()) {
            return;
        }
        try {
            String responseJson = objectMapper.writeValueAsString(response);
            String entryJson = objectMapper.writeValueAsString(
                    new CachedIdempotencyEntry(requestHash, responseJson)
            );
            redisTemplate.opsForValue().set(CACHE_KEY_PREFIX + normalizedUuid, entryJson, ttl);
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Failed to populate Redis idempotency cache for key={}", normalizedUuid, ex);
        }
    }

    private void releaseRedisLockSafely(String lockKey, String lockToken) {
        if (lockToken == null) {
            return;
        }
        try {
            redisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(lockKey), lockToken);
        } catch (DataAccessException ex) {
            log.warn("Failed to release Redis idempotency lock={}", lockKey, ex);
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

    private String computeRequestHash(OrderRequest orderRequest) {
        List<CanonicalItem> canonicalItems = orderRequest.orderLineItemsDtoList().stream()
                .map(this::toCanonicalItem)
                .toList();
        return sha256(objectMapper.writeValueAsString(canonicalItems));
    }

    private CanonicalItem toCanonicalItem(OrderLineItemsDto item) {
        String normalizedPrice = item.price() == null
                ? "null"
                : item.price().stripTrailingZeros().toPlainString();
        return new CanonicalItem(item.productId(), normalizedPrice, item.quantity());
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }

    private IdempotencyPayloadMismatchException payloadMismatchException(String idempotencyKey) {
        return new IdempotencyPayloadMismatchException(
                "Idempotency-Key " + idempotencyKey + " đã được sử dụng cho một payload khác"
        );
    }

    private IdempotencyInProgressException inProgressException(String idempotencyKey) {
        return new IdempotencyInProgressException(
                "Đơn hàng với mã " + idempotencyKey + " đang được xử lý, vui lòng thử lại sau"
        );
    }

    private record CanonicalItem(Long productId, String price, Integer quantity) {
    }

    private record CachedIdempotencyEntry(String requestHash, String responseBody) {
    }

    private record LockAttempt(String lockToken, IdempotentOrderResult replay) {
    }
}
