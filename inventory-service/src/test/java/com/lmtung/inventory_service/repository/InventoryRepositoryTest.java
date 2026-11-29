package com.lmtung.inventory_service.repository;

import com.lmtung.inventory_service.model.Inventory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class InventoryRepositoryTest {

    @Autowired
    private InventoryRepository inventoryRepository;

    @Test
    void deductQuantityIfAvailable_shouldDeductOnlyWhenEnoughStock() {
        inventoryRepository.saveAndFlush(Inventory.builder()
                .productId(100L)
                .quantity(10)
                .build());

        int firstAttempt = inventoryRepository.deductQuantityIfAvailable(100L, 4);
        assertThat(firstAttempt).isEqualTo(1);
        assertThat(inventoryRepository.findByProductId(100L))
                .get()
                .extracting(Inventory::getQuantity)
                .isEqualTo(6);

        int insufficientAttempt = inventoryRepository.deductQuantityIfAvailable(100L, 7);
        assertThat(insufficientAttempt).isEqualTo(0);
        assertThat(inventoryRepository.findByProductId(100L))
                .get()
                .extracting(Inventory::getQuantity)
                .isEqualTo(6);
    }
}
