package com.lmtung.inventory_service.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record InventoryDeductRequest(
        @NotEmpty(message = "Items must contain at least one item")
        @Valid
        List<InventoryItemRequest> items
) {
}
