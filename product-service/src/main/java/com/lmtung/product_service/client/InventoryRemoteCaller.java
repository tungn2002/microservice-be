package com.lmtung.product_service.client;

import com.lmtung.product_service.dto.InventoryQuantityResponse;
import com.lmtung.product_service.exception.InventoryServiceTimeoutException;
import com.lmtung.product_service.exception.InventoryServiceUnavailableException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;

@Slf4j
@Component
public class InventoryRemoteCaller {

    public static final String RESILIENCE_INSTANCE_NAME = "inventoryService";

    private final InventoryClient inventoryClient;
    private final Executor inventoryExecutor;

    public InventoryRemoteCaller(
            InventoryClient inventoryClient,
            @Qualifier("inventoryExecutor") Executor inventoryExecutor) {
        this.inventoryClient = inventoryClient;
        this.inventoryExecutor = inventoryExecutor;
    }

    @Retry(name = RESILIENCE_INSTANCE_NAME, fallbackMethod = "getQuantityFallback")
    @CircuitBreaker(name = RESILIENCE_INSTANCE_NAME)
    @TimeLimiter(name = RESILIENCE_INSTANCE_NAME)
    public CompletableFuture<Integer> getQuantityAsync(Long productId) {
        return CompletableFuture.supplyAsync(() -> fetchQuantity(productId), inventoryExecutor);
    }

    private Integer fetchQuantity(Long productId) {
        try {
            InventoryQuantityResponse response = inventoryClient.getQuantityByProductId(productId);
            return response != null && response.quantity() != null ? response.quantity() : 0;
        } catch (FeignException.NotFound ex) {
            log.warn("Inventory record not found for productId: {}, defaulting quantity to 0", productId);
            return 0;
        }
    }

    @SuppressWarnings("unused")
    private CompletableFuture<Integer> getQuantityFallback(Long productId, Throwable ex) {
        Throwable rootCause = unwrapCause(ex);
        if (rootCause instanceof TimeoutException) {
            log.error("TimeLimiter timed out calling inventory-service for productId: {}", productId, rootCause);
            return CompletableFuture.failedFuture(new InventoryServiceTimeoutException(
                    "Inventory service timed out for productId: " + productId, rootCause));
        }
        log.error("CircuitBreaker fallback triggered for inventory-service, productId: {}, cause: {}",
                productId, rootCause.getMessage(), rootCause);
        return CompletableFuture.failedFuture(new InventoryServiceUnavailableException(
                "Inventory service is unavailable for productId: " + productId, rootCause));
    }

    private Throwable unwrapCause(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current != current.getCause()
                && (current instanceof CompletionException || current instanceof ExecutionException)) {
            current = current.getCause();
        }
        return current;
    }
}
