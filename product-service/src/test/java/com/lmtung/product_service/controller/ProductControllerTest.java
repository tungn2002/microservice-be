package com.lmtung.product_service.controller;

import com.lmtung.product_service.dto.CreateProductRequest;
import com.lmtung.product_service.dto.PageResponse;
import com.lmtung.product_service.dto.ProductDetailResponse;
import com.lmtung.product_service.dto.ProductResponse;
import com.lmtung.product_service.exception.GlobalExceptionHandler;
import com.lmtung.product_service.exception.InventoryServiceTimeoutException;
import com.lmtung.product_service.exception.InventoryServiceUnavailableException;
import com.lmtung.product_service.exception.ProductNotFoundException;
import com.lmtung.product_service.service.ProductService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductController.class)
@Import(GlobalExceptionHandler.class)
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProductService productService;

    @Test
    void createProduct_shouldReturnCreatedProduct() throws Exception {
        CreateProductRequest request = new CreateProductRequest(
                "Wireless Mouse",
                new BigDecimal("49.50"),
                "Ergonomic wireless mouse"
        );
        ProductResponse response = new ProductResponse(
                1L,
                "Wireless Mouse",
                new BigDecimal("49.50"),
                "Ergonomic wireless mouse"
        );

        when(productService.createProduct(any(CreateProductRequest.class))).thenReturn(response);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Wireless Mouse"))
                .andExpect(jsonPath("$.price").value(49.50))
                .andExpect(jsonPath("$.description").value("Ergonomic wireless mouse"));

        verify(productService).createProduct(request);
    }

    @Test
    void createProduct_whenInvalidPayload_shouldReturnBadRequest() throws Exception {
        CreateProductRequest invalidRequest = new CreateProductRequest(
                "   ",
                new BigDecimal("-5.00"),
                "Invalid product"
        );

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.price").exists());

        verifyNoInteractions(productService);
    }

    @Test
    void getProducts_shouldReturnDefaultFirstPageWithTenItemsPerPage() throws Exception {
        PageResponse<ProductResponse> pageResponse = new PageResponse<>(
                List.of(new ProductResponse(1L, "Keyboard", new BigDecimal("99.00"), "Mechanical")),
                0,
                10,
                1L,
                1,
                true,
                true
        );

        when(productService.getProducts(0)).thenReturn(pageResponse);

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Keyboard"));

        verify(productService).getProducts(0);
    }

    @Test
    void getProducts_withPageParam_shouldDelegateToService() throws Exception {
        PageResponse<ProductResponse> pageResponse = new PageResponse<>(
                List.of(),
                2,
                10,
                20L,
                2,
                false,
                true
        );

        when(productService.getProducts(2)).thenReturn(pageResponse);

        mockMvc.perform(get("/api/products").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(10));

        verify(productService).getProducts(2);
    }

    @Test
    void getProducts_whenPageIsNegative_shouldReturnBadRequest() throws Exception {
        when(productService.getProducts(-1)).thenThrow(new IllegalArgumentException("Page index must not be less than zero"));

        mockMvc.perform(get("/api/products").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Page index must not be less than zero"));
    }

    @Test
    void getProductById_whenFound_shouldReturnProductDetailWithQuantity() throws Exception {
        ProductDetailResponse response = new ProductDetailResponse(
                1L,
                "Mechanical Keyboard",
                new BigDecimal("129.99"),
                "RGB hot-swappable keyboard",
                15
        );

        when(productService.getProductById(1L)).thenReturn(response);

        mockMvc.perform(get("/api/products/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Mechanical Keyboard"))
                .andExpect(jsonPath("$.price").value(129.99))
                .andExpect(jsonPath("$.description").value("RGB hot-swappable keyboard"))
                .andExpect(jsonPath("$.quantity").value(15));

        verify(productService).getProductById(1L);
    }

    @Test
    void getProductById_whenNotFound_shouldReturnNotFound() throws Exception {
        when(productService.getProductById(99L))
                .thenThrow(new ProductNotFoundException("Product not found with id: 99"));

        mockMvc.perform(get("/api/products/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found with id: 99"));
    }

    @Test
    void getProductById_whenIdInvalid_shouldReturnBadRequest() throws Exception {
        when(productService.getProductById(0L))
                .thenThrow(new IllegalArgumentException("Product ID must be a positive number"));

        mockMvc.perform(get("/api/products/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Product ID must be a positive number"));
    }

    @Test
    void getProductById_whenIdTypeMismatch_shouldReturnBadRequest() throws Exception {
        mockMvc.perform(get("/api/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'id', expected Long"));

        verifyNoInteractions(productService);
    }

    @Test
    void getProductById_whenInventoryUnavailable_shouldReturnServiceUnavailable() throws Exception {
        when(productService.getProductById(1L))
                .thenThrow(new InventoryServiceUnavailableException("Inventory service is unavailable for productId: 1", new RuntimeException()));

        mockMvc.perform(get("/api/products/1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("Inventory service is unavailable for productId: 1"));
    }

    @Test
    void getProductById_whenInventoryTimesOut_shouldReturnGatewayTimeout() throws Exception {
        when(productService.getProductById(1L))
                .thenThrow(new InventoryServiceTimeoutException("Inventory service timed out for productId: 1", new RuntimeException()));

        mockMvc.perform(get("/api/products/1"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504))
                .andExpect(jsonPath("$.message").value("Inventory service timed out for productId: 1"));
    }
}
