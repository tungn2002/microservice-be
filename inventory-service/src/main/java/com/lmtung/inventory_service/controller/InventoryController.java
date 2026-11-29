package com.lmtung.inventory_service.controller;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryDeductResponse;
import com.lmtung.inventory_service.service.InventoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @PostMapping("/deduct")
    public ResponseEntity<InventoryDeductResponse> deductStock(@Valid @RequestBody InventoryDeductRequest request) {
        return ResponseEntity.ok(inventoryService.deductStock(request));
    }
}
