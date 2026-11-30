package com.lmtung.inventory_service.controller;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryDeductResponse;
import com.lmtung.inventory_service.dto.InventoryQuantityResponse;
import com.lmtung.inventory_service.service.InventoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @GetMapping("/{productId}/quantity")
    public ResponseEntity<InventoryQuantityResponse> getQuantityByProductId(@PathVariable Long productId) {
        return ResponseEntity.ok(inventoryService.getQuantityByProductId(productId));
    }

    @PostMapping("/deduct")
    public ResponseEntity<InventoryDeductResponse> deductStock(@Valid @RequestBody InventoryDeductRequest request) {
        return ResponseEntity.ok(inventoryService.deductStock(request));
    }
}
