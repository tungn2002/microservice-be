package com.lmtung.inventory_service.config;

import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.repository.InventoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryDataSeederTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @InjectMocks
    private InventoryDataSeeder seeder;

    @Test
    void run_whenDatabaseEmpty_shouldSeedInitialInventories() {
        when(inventoryRepository.count()).thenReturn(0L);

        seeder.run(new DefaultApplicationArguments());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Inventory>> captor = ArgumentCaptor.forClass(List.class);
        verify(inventoryRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(5);
        assertThat(captor.getValue())
                .extracting(Inventory::getProductId)
                .containsExactly(1L, 2L, 3L, 4L, 5L);
    }

    @Test
    void run_whenDatabaseAlreadyHasData_shouldSkipSeeding() {
        when(inventoryRepository.count()).thenReturn(5L);

        seeder.run(new DefaultApplicationArguments());

        verify(inventoryRepository, never()).saveAll(anyList());
    }
}
