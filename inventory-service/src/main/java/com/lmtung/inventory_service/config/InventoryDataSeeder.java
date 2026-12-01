package com.lmtung.inventory_service.config;

import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.repository.InventoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Seeds initial stock quantities on startup only when the inventories table is empty.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class InventoryDataSeeder implements ApplicationRunner {

    private final InventoryRepository inventoryRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        long existingCount = inventoryRepository.count();
        if (existingCount > 0) {
            log.info("Skipping inventory-service DB seed: {} existing record(s) found", existingCount);
            return;
        }

        List<Inventory> inventories = List.of(
                Inventory.builder().productId(1L).quantity(50).build(),
                Inventory.builder().productId(2L).quantity(20).build(),
                Inventory.builder().productId(3L).quantity(100).build(),
                Inventory.builder().productId(4L).quantity(15).build(),
                Inventory.builder().productId(5L).quantity(0).build()
        );

        inventoryRepository.saveAll(inventories);
        log.info("Seeded {} initial inventory records into inventory_service DB", inventories.size());
    }
}
