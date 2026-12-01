package com.lmtung.order_service.controller;

import com.lmtung.order_service.dto.IdempotentOrderResult;
import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderLineItemsResponse;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.exception.GlobalExceptionHandler;
import com.lmtung.order_service.exception.IdempotencyInProgressException;
import com.lmtung.order_service.exception.IdempotencyPayloadMismatchException;
import com.lmtung.order_service.exception.OrderNotFoundException;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.service.OrderIdempotencyService;
import com.lmtung.order_service.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
@Import(GlobalExceptionHandler.class)
class OrderControllerTest {

    private static final String IDEMPOTENCY_KEY = "11111111-1111-4111-8111-111111111111";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private OrderIdempotencyService orderIdempotencyService;

    @Test
    void placeOrder_shouldReturnCreatedOrderWithPendingStatus() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(101L, new BigDecimal("199.99"), 2)
        ));
        OrderResponse response = new OrderResponse(
                1L,
                IDEMPOTENCY_KEY,
                OrderStatus.PENDING,
                null,
                List.of(new OrderLineItemsResponse(10L, 101L, new BigDecimal("199.99"), 2))
        );

        when(orderIdempotencyService.placeOrder(eq(IDEMPOTENCY_KEY), any(OrderRequest.class)))
                .thenReturn(new IdempotentOrderResult(response, 201, false));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.orderNumber").value(IDEMPOTENCY_KEY))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.orderLineItemsList[0].id").value(10))
                .andExpect(jsonPath("$.orderLineItemsList[0].productId").value(101))
                .andExpect(jsonPath("$.orderLineItemsList[0].price").value(199.99))
                .andExpect(jsonPath("$.orderLineItemsList[0].quantity").value(2));

        verify(orderIdempotencyService).placeOrder(IDEMPOTENCY_KEY, request);
    }

    @Test
    void placeOrder_whenReplayed_shouldReturnOkWithReplayHeader() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(101L, new BigDecimal("199.99"), 2)
        ));
        OrderResponse response = new OrderResponse(
                1L,
                IDEMPOTENCY_KEY,
                OrderStatus.CONFIRMED,
                null,
                List.of(new OrderLineItemsResponse(10L, 101L, new BigDecimal("199.99"), 2))
        );

        when(orderIdempotencyService.placeOrder(eq(IDEMPOTENCY_KEY), any(OrderRequest.class)))
                .thenReturn(new IdempotentOrderResult(response, 200, true));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void placeOrder_whenMissingIdempotencyKeyHeader_shouldReturnBadRequest() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(101L, new BigDecimal("199.99"), 2)
        ));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Required header 'Idempotency-Key' is missing"));

        verifyNoInteractions(orderIdempotencyService);
    }

    @Test
    void placeOrder_whenPayloadMismatch_shouldReturnUnprocessableEntity() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(101L, new BigDecimal("199.99"), 2)
        ));
        when(orderIdempotencyService.placeOrder(eq(IDEMPOTENCY_KEY), any(OrderRequest.class)))
                .thenThrow(new IdempotencyPayloadMismatchException("Idempotency-Key mismatch"));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value("Idempotency-Key mismatch"));
    }

    @Test
    void placeOrder_whenInProgress_shouldReturnConflict() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(101L, new BigDecimal("199.99"), 2)
        ));
        when(orderIdempotencyService.placeOrder(eq(IDEMPOTENCY_KEY), any(OrderRequest.class)))
                .thenThrow(new IdempotencyInProgressException("Order is in progress"));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Order is in progress"));
    }

    @Test
    void placeOrder_whenEmptyLineItems_shouldReturnBadRequest() throws Exception {
        OrderRequest invalidRequest = new OrderRequest(List.of());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.orderLineItemsDtoList").exists());

        verifyNoInteractions(orderIdempotencyService);
    }

    @Test
    void placeOrder_whenInvalidItemFields_shouldReturnBadRequest() throws Exception {
        OrderRequest invalidRequest = new OrderRequest(List.of(
                new OrderLineItemsDto(0L, new BigDecimal("-1.00"), 0)
        ));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors['orderLineItemsDtoList[0].productId']").exists())
                .andExpect(jsonPath("$.errors['orderLineItemsDtoList[0].price']").exists())
                .andExpect(jsonPath("$.errors['orderLineItemsDtoList[0].quantity']").exists());

        verifyNoInteractions(orderIdempotencyService);
    }

    @Test
    void getOrderById_whenFound_shouldReturnOrder() throws Exception {
        OrderResponse response = new OrderResponse(
                1L,
                "ORD-12345",
                OrderStatus.CONFIRMED,
                null,
                List.of(new OrderLineItemsResponse(10L, 101L, new BigDecimal("199.99"), 2))
        );

        when(orderService.getOrderById(1L)).thenReturn(response);

        mockMvc.perform(get("/api/orders/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        verify(orderService).getOrderById(1L);
    }

    @Test
    void getOrderById_whenNotFound_shouldReturnNotFound() throws Exception {
        when(orderService.getOrderById(99L)).thenThrow(new OrderNotFoundException("Order not found with id: 99"));

        mockMvc.perform(get("/api/orders/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Order not found with id: 99"));
    }
}
