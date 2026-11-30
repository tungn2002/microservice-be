package com.lmtung.inventory_service.service;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryDeductResponse;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.dto.InventoryQuantityResponse;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.repository.InventoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @InjectMocks
    private InventoryService inventoryService;

    @Test
    void getQuantityByProductId_whenFound_shouldReturnQuantity() {
        when(inventoryRepository.findByProductId(10L)).thenReturn(Optional.of(
                Inventory.builder().id(1L).productId(10L).quantity(25).build()
        ));

        InventoryQuantityResponse response = inventoryService.getQuantityByProductId(10L);

        assertThat(response.productId()).isEqualTo(10L);
        assertThat(response.quantity()).isEqualTo(25);
        verify(inventoryRepository).findByProductId(10L);
    }

    @Test
    void getQuantityByProductId_whenMissing_shouldThrowInventoryNotFoundException() {
        when(inventoryRepository.findByProductId(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.getQuantityByProductId(99L))
                .isInstanceOf(InventoryNotFoundException.class)
                .hasMessageContaining("99");

        verify(inventoryRepository).findByProductId(99L);
    }

    @Test
    void getQuantityByProductId_whenProductIdInvalid_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> inventoryService.getQuantityByProductId(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");

        assertThatThrownBy(() -> inventoryService.getQuantityByProductId(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");

        verifyNoInteractions(inventoryRepository);
    }

    @Test
    void deductStock_whenStockAvailable_shouldDeductInSortedProductIdOrderAndReturnRemaining() {
        InventoryDeductRequest request = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(20L, 3),
                new InventoryItemRequest(10L, 2),
                new InventoryItemRequest(10L, 1)
        ));

        when(inventoryRepository.deductQuantityIfAvailable(10L, 3)).thenReturn(1);
        when(inventoryRepository.deductQuantityIfAvailable(20L, 3)).thenReturn(1);
        when(inventoryRepository.findByProductIdIn(List.of(10L, 20L))).thenReturn(List.of(
                Inventory.builder().id(1L).productId(10L).quantity(7).build(),
                Inventory.builder().id(2L).productId(20L).quantity(2).build()
        ));

        InventoryDeductResponse response = inventoryService.deductStock(request);

        InOrder order = inOrder(inventoryRepository);
        order.verify(inventoryRepository).deductQuantityIfAvailable(10L, 3);
        order.verify(inventoryRepository).deductQuantityIfAvailable(20L, 3);
        order.verify(inventoryRepository).findByProductIdIn(List.of(10L, 20L));

        assertThat(response.success()).isTrue();
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).productId()).isEqualTo(10L);
        assertThat(response.items().get(0).remainingQuantity()).isEqualTo(7);
        assertThat(response.items().get(1).productId()).isEqualTo(20L);
        assertThat(response.items().get(1).remainingQuantity()).isEqualTo(2);
    }

    @Test
    void deductStock_whenInsufficientStock_shouldThrowInsufficientStockException() {
        InventoryDeductRequest request = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(10L, 5)
        ));

        when(inventoryRepository.deductQuantityIfAvailable(10L, 5)).thenReturn(0);
        when(inventoryRepository.findByProductId(10L)).thenReturn(Optional.of(
                Inventory.builder().id(1L).productId(10L).quantity(2).build()
        ));

        assertThatThrownBy(() -> inventoryService.deductStock(request))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("10")
                .hasMessageContaining("available: 2")
                .hasMessageContaining("requested: 5");

        verify(inventoryRepository).deductQuantityIfAvailable(10L, 5);
        verify(inventoryRepository).findByProductId(10L);
    }

    @Test
    void deductStock_whenProductInventoryMissing_shouldThrowInventoryNotFoundException() {
        InventoryDeductRequest request = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(99L, 1)
        ));

        when(inventoryRepository.deductQuantityIfAvailable(99L, 1)).thenReturn(0);
        when(inventoryRepository.findByProductId(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.deductStock(request))
                .isInstanceOf(InventoryNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void deductStock_whenRequestNullOrEmpty_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> inventoryService.deductStock(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be null");

        assertThatThrownBy(() -> inventoryService.deductStock(new InventoryDeductRequest(List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one item");

        verifyNoInteractions(inventoryRepository);
    }
}
