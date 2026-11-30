package com.lmtung.inventory_service.dto;

import com.lmtung.inventory_service.model.Inventory;

public record InventoryQuantityResponse(
        Long productId,
        Integer quantity
) {

    public static InventoryQuantityResponse from(Inventory inventory) {
        return new InventoryQuantityResponse(
                inventory.getProductId(),
                inventory.getQuantity()
        );
    }
}

