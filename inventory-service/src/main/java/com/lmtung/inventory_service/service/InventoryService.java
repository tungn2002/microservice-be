package com.lmtung.inventory_service.service;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryDeductResponse;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.dto.InventoryItemResponse;
import com.lmtung.inventory_service.dto.InventoryQuantityResponse;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.repository.InventoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryRepository inventoryRepository;

    @Transactional(readOnly = true)
    public InventoryQuantityResponse getQuantityByProductId(Long productId) {
        if (productId == null || productId <= 0) {
            throw new IllegalArgumentException("Product ID must be a positive number");
        }

        Inventory inventory = inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> new InventoryNotFoundException("Inventory not found for productId: " + productId));

        return InventoryQuantityResponse.from(inventory);
    }

    @Transactional
    public InventoryDeductResponse deductStock(InventoryDeductRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("InventoryDeductRequest must not be null");
        }
        if (request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("Items must contain at least one item");
        }

        // Aggregate duplicate productIds and sort keys to prevent row-lock deadlocks.
        Map<Long, Integer> quantitiesByProductId = aggregateRequestedQuantities(request.items());

        for (Map.Entry<Long, Integer> entry : quantitiesByProductId.entrySet()) {
            deductSingleProduct(entry.getKey(), entry.getValue());
        }

        List<Long> productIds = List.copyOf(quantitiesByProductId.keySet());
        List<InventoryItemResponse> updatedItems = inventoryRepository.findByProductIdIn(productIds).stream()
                .sorted(Comparator.comparing(Inventory::getProductId))
                .map(InventoryItemResponse::from)
                .toList();

        return new InventoryDeductResponse(true, "Stock deducted successfully", updatedItems);
    }

    private Map<Long, Integer> aggregateRequestedQuantities(List<InventoryItemRequest> items) {
        Map<Long, Integer> aggregated = new TreeMap<>();
        for (InventoryItemRequest item : items) {
            aggregated.merge(item.productId(), item.quantity(), Math::addExact);
        }
        return aggregated;
    }

    private void deductSingleProduct(Long productId, Integer requestedQuantity) {
        int updatedRows = inventoryRepository.deductQuantityIfAvailable(productId, requestedQuantity);
        if (updatedRows > 0) {
            return;
        }

        Inventory existing = inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> new InventoryNotFoundException("Inventory not found for productId: " + productId));

        throw new InsufficientStockException(
                "Insufficient stock for productId: " + productId
                        + ", available: " + existing.getQuantity()
                        + ", requested: " + requestedQuantity
        );
    }
}
