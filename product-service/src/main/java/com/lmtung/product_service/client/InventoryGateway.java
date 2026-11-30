package com.lmtung.product_service.client;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletionException;

@Component
@RequiredArgsConstructor
public class InventoryGateway {

    public static final String CIRCUIT_BREAKER_NAME = InventoryRemoteCaller.RESILIENCE_INSTANCE_NAME;

    private final InventoryRemoteCaller inventoryRemoteCaller;

    public Integer getQuantityByProductId(Long productId) {
        try {
            return inventoryRemoteCaller.getQuantityAsync(productId).join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw ex;
        }
    }
}
