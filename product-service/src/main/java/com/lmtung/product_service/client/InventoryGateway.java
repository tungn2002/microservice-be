package com.lmtung.product_service.client;

import com.lmtung.product_service.dto.InventoryQuantityResponse;
import com.lmtung.product_service.exception.InventoryServiceUnavailableException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryGateway {

    public static final String CIRCUIT_BREAKER_NAME = "inventoryService";

    private final InventoryClient inventoryClient;

    @CircuitBreaker(name = CIRCUIT_BREAKER_NAME, fallbackMethod = "getQuantityFallback")
    public Integer getQuantityByProductId(Long productId) {
        try {
            InventoryQuantityResponse response = inventoryClient.getQuantityByProductId(productId);
            return response != null && response.quantity() != null ? response.quantity() : 0;
        } catch (FeignException.NotFound ex) {
            log.warn("Inventory record not found for productId: {}, defaulting quantity to 0", productId);
            return 0;
        }
    }

    @SuppressWarnings("unused")
    private Integer getQuantityFallback(Long productId, Throwable ex) {
        log.error("CircuitBreaker fallback triggered for inventory-service, productId: {}, cause: {}",
                productId, ex.getMessage(), ex);
        throw new InventoryServiceUnavailableException(
                "Inventory service is unavailable for productId: " + productId, ex);
    }
}
