package com.lmtung.inventory_service.service;

import com.lmtung.inventory_service.config.TraceparentProvider;
import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.model.OutboxEvent;
import com.lmtung.inventory_service.model.ProcessedOrder;
import com.lmtung.inventory_service.repository.OutboxEventRepository;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventorySagaServiceTest {

    @Mock
    private InventoryService inventoryService;

    @Mock
    private ProcessedOrderRepository processedOrderRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private TraceparentProvider traceparentProvider;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private InventorySagaService inventorySagaService;

    @BeforeEach
    void setUp() {
        inventorySagaService = new InventorySagaService(
                inventoryService, processedOrderRepository, outboxEventRepository, objectMapper, traceparentProvider
        );
    }

    @Test
    void processOrderDeduction_whenNewOrder_shouldDeductStockAndSaveProcessedOrderAndOutbox() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                100L,
                "ORD-100",
                List.of(new OrderCreatedEvent.OrderItemEvent(1L, 3)),
                Instant.now()
        );
        when(processedOrderRepository.existsByEventId("evt-100")).thenReturn(false);
        when(processedOrderRepository.existsByOrderId(100L)).thenReturn(false);

        inventorySagaService.processOrderDeduction(event, "evt-100");

        ArgumentCaptor<InventoryDeductRequest> requestCaptor = ArgumentCaptor.forClass(InventoryDeductRequest.class);
        verify(inventoryService).deductStock(requestCaptor.capture());
        assertThat(requestCaptor.getValue().items()).containsExactly(new InventoryItemRequest(1L, 3));

        ArgumentCaptor<ProcessedOrder> processedCaptor = ArgumentCaptor.forClass(ProcessedOrder.class);
        verify(processedOrderRepository).save(processedCaptor.capture());
        assertThat(processedCaptor.getValue().getOrderId()).isEqualTo(100L);
        assertThat(processedCaptor.getValue().getEventId()).isEqualTo("evt-100");
        assertThat(processedCaptor.getValue().getStatus()).isEqualTo("CONFIRMED");

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        OutboxEvent outbox = outboxCaptor.getValue();
        assertThat(outbox.getEventType()).isEqualTo("OrderInventoryConfirmed");
        assertThat(outbox.getRouteTopic()).isEqualTo("order-inventory-events");

        OrderInventoryResultEvent result = objectMapper.readValue(outbox.getPayload(), OrderInventoryResultEvent.class);
        assertThat(result.orderId()).isEqualTo(100L);
        assertThat(result.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CONFIRMED);
    }

    @Test
    void recordCancelledOutcome_whenNewOrder_shouldSaveProcessedOrderAndCancelledOutbox() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                101L,
                "ORD-101",
                List.of(new OrderCreatedEvent.OrderItemEvent(5L, 2)),
                Instant.now()
        );
        when(processedOrderRepository.existsByOrderId(101L)).thenReturn(false);

        inventorySagaService.recordCancelledOutcome(event, "evt-101", "Insufficient stock");

        ArgumentCaptor<ProcessedOrder> processedCaptor = ArgumentCaptor.forClass(ProcessedOrder.class);
        verify(processedOrderRepository).save(processedCaptor.capture());
        assertThat(processedCaptor.getValue().getStatus()).isEqualTo("CANCELLED");
        assertThat(processedCaptor.getValue().getReason()).isEqualTo("Insufficient stock");

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo("OrderInventoryCancelled");
        OrderInventoryResultEvent result = objectMapper.readValue(
                outboxCaptor.getValue().getPayload(), OrderInventoryResultEvent.class
        );
        assertThat(result.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CANCELLED);
        assertThat(result.reason()).isEqualTo("Insufficient stock");
    }

    @Test
    void processOrderDeduction_whenAlreadyProcessed_shouldSkipDuplicateDeductionAndOutbox() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                100L,
                "ORD-100",
                List.of(new OrderCreatedEvent.OrderItemEvent(1L, 3)),
                Instant.now()
        );
        when(processedOrderRepository.existsByOrderId(100L)).thenReturn(true);

        inventorySagaService.processOrderDeduction(event);

        verifyNoInteractions(inventoryService, outboxEventRepository);
        verify(processedOrderRepository, never()).save(any());
    }

    @Test
    void processOrderDeduction_whenItemsEmpty_shouldThrowIllegalArgumentException() {
        OrderCreatedEvent event = new OrderCreatedEvent(100L, "ORD-100", List.of(), Instant.now());

        assertThatThrownBy(() -> inventorySagaService.processOrderDeduction(event))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one item");

        verifyNoInteractions(inventoryService, processedOrderRepository, outboxEventRepository);
    }
}
