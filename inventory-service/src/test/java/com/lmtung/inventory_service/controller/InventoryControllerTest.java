package com.lmtung.inventory_service.controller;

import com.lmtung.inventory_service.dto.InventoryDeductRequest;
import com.lmtung.inventory_service.dto.InventoryDeductResponse;
import com.lmtung.inventory_service.dto.InventoryItemRequest;
import com.lmtung.inventory_service.dto.InventoryItemResponse;
import com.lmtung.inventory_service.dto.InventoryQuantityResponse;
import com.lmtung.inventory_service.exception.GlobalExceptionHandler;
import com.lmtung.inventory_service.exception.InsufficientStockException;
import com.lmtung.inventory_service.exception.InventoryNotFoundException;
import com.lmtung.inventory_service.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InventoryController.class)
@Import(GlobalExceptionHandler.class)
class InventoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private InventoryService inventoryService;

    @Test
    void getQuantityByProductId_whenFound_shouldReturnOkWithQuantity() throws Exception {
        when(inventoryService.getQuantityByProductId(1L))
                .thenReturn(new InventoryQuantityResponse(1L, 15));

        mockMvc.perform(get("/api/inventory/1/quantity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(1))
                .andExpect(jsonPath("$.quantity").value(15));

        verify(inventoryService).getQuantityByProductId(1L);
    }

    @Test
    void getQuantityByProductId_whenNotFound_shouldReturnNotFound() throws Exception {
        when(inventoryService.getQuantityByProductId(99L))
                .thenThrow(new InventoryNotFoundException("Inventory not found for productId: 99"));

        mockMvc.perform(get("/api/inventory/99/quantity"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Inventory not found for productId: 99"));
    }

    @Test
    void getQuantityByProductId_whenProductIdInvalid_shouldReturnBadRequest() throws Exception {
        when(inventoryService.getQuantityByProductId(0L))
                .thenThrow(new IllegalArgumentException("Product ID must be a positive number"));

        mockMvc.perform(get("/api/inventory/0/quantity"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Product ID must be a positive number"));
    }

    @Test
    void deductStock_whenInStock_shouldReturnOkWithRemainingQuantities() throws Exception {
        InventoryDeductRequest request = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(1L, 2)
        ));
        InventoryDeductResponse response = new InventoryDeductResponse(
                true,
                "Stock deducted successfully",
                List.of(new InventoryItemResponse(10L, 1L, 8))
        );

        when(inventoryService.deductStock(any(InventoryDeductRequest.class))).thenReturn(response);

        mockMvc.perform(post("/api/inventory/deduct")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.items[0].productId").value(1))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(8));

        verify(inventoryService).deductStock(request);
    }

    @Test
    void deductStock_whenInvalidPayload_shouldReturnBadRequest() throws Exception {
        InventoryDeductRequest invalidRequest = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(null, 0)
        ));

        mockMvc.perform(post("/api/inventory/deduct")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors['items[0].productId']").exists())
                .andExpect(jsonPath("$.errors['items[0].quantity']").exists());

        verifyNoInteractions(inventoryService);
    }

    @Test
    void deductStock_whenInsufficientStock_shouldReturnConflict() throws Exception {
        InventoryDeductRequest request = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(1L, 50)
        ));

        when(inventoryService.deductStock(any(InventoryDeductRequest.class)))
                .thenThrow(new InsufficientStockException("Insufficient stock for productId: 1, available: 5, requested: 50"));

        mockMvc.perform(post("/api/inventory/deduct")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Insufficient stock for productId: 1, available: 5, requested: 50"));
    }

    @Test
    void deductStock_whenInventoryNotFound_shouldReturnNotFound() throws Exception {
        InventoryDeductRequest request = new InventoryDeductRequest(List.of(
                new InventoryItemRequest(99L, 1)
        ));

        when(inventoryService.deductStock(any(InventoryDeductRequest.class)))
                .thenThrow(new InventoryNotFoundException("Inventory not found for productId: 99"));

        mockMvc.perform(post("/api/inventory/deduct")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Inventory not found for productId: 99"));
    }
}
