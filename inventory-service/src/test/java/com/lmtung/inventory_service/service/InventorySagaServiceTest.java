package com.lmtung.inventory_service.service;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.model.ProcessedOrder;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventorySagaServiceTest {

    @Mock
    private InventoryService inventoryService;

    @Mock
    private ProcessedOrderRepository processedOrderRepository;

    @InjectMocks
    private InventorySagaService inventorySagaService;

    @Test
    void processOrderDeduction_whenNewOrder_shouldDeductStockAndSaveProcessedOrder() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                100L,
                "ORD-100",
                List.of(new OrderCreatedEvent.OrderItemEvent(1L, 3)),
                Instant.now()
        );
        when(processedOrderRepository.existsByOrderId(100L)).thenReturn(false);

        inventorySagaService.processOrderDeduction(event);

        ArgumentCaptor<InventoryDeductRequest> requestCaptor = ArgumentCaptor.forClass(InventoryDeductRequest.class);
        verify(inventoryService).deductStock(requestCaptor.capture());
        assertThat(requestCaptor.getValue().items()).containsExactly(new InventoryItemRequest(1L, 3));

        ArgumentCaptor<ProcessedOrder> processedCaptor = ArgumentCaptor.forClass(ProcessedOrder.class);
        verify(processedOrderRepository).save(processedCaptor.capture());
        assertThat(processedCaptor.getValue().getOrderId()).isEqualTo(100L);
        assertThat(processedCaptor.getValue().getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    void processOrderDeduction_whenAlreadyProcessed_shouldSkipDuplicateDeduction() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                100L,
                "ORD-100",
                List.of(new OrderCreatedEvent.OrderItemEvent(1L, 3)),
                Instant.now()
        );
        when(processedOrderRepository.existsByOrderId(100L)).thenReturn(true);

        inventorySagaService.processOrderDeduction(event);

        verifyNoInteractions(inventoryService);
        verify(processedOrderRepository).existsByOrderId(100L);
        verify(processedOrderRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void processOrderDeduction_whenItemsEmpty_shouldThrowIllegalArgumentException() {
        OrderCreatedEvent event = new OrderCreatedEvent(100L, "ORD-100", List.of(), Instant.now());

        assertThatThrownBy(() -> inventorySagaService.processOrderDeduction(event))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one item");

        verifyNoInteractions(inventoryService, processedOrderRepository);
    }
}
