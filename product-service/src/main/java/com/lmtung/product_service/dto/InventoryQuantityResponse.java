package com.lmtung.product_service.dto;

public record InventoryQuantityResponse(
        Long productId,
        Integer quantity
) {
}
