package com.lmtung.product_service.client;

import com.lmtung.product_service.dto.InventoryQuantityResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(
        name = "inventory-service",
        url = "${inventory.service.url:http://localhost:8082}"
)
public interface InventoryClient {

    @GetMapping("/api/inventory/{productId}/quantity")
    InventoryQuantityResponse getQuantityByProductId(@PathVariable("productId") Long productId);
}
