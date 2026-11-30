package com.lmtung.inventory_service.dto;

import com.lmtung.inventory_service.model.Inventory;

public record InventoryItemResponse(
        Long id,
        Long productId,
        Integer remainingQuantity
) {

    public static InventoryItemResponse from(Inventory inventory) {
        return new InventoryItemResponse(
                inventory.getId(),
                inventory.getProductId(),
                inventory.getQuantity()
        );
    }
}
