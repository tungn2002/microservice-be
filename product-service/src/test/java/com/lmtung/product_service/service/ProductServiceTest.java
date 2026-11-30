package com.lmtung.product_service.service;

import com.lmtung.product_service.client.InventoryClient;
import com.lmtung.product_service.dto.CreateProductRequest;
import com.lmtung.product_service.dto.InventoryQuantityResponse;
import com.lmtung.product_service.dto.PageResponse;
import com.lmtung.product_service.dto.ProductDetailResponse;
import com.lmtung.product_service.dto.ProductResponse;
import com.lmtung.product_service.exception.InventoryServiceUnavailableException;
import com.lmtung.product_service.exception.ProductNotFoundException;
import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.repository.ProductRepository;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private InventoryClient inventoryClient;

    @InjectMocks
    private ProductService productService;

    @Test
    void createProduct_shouldSaveAndReturnProductResponse() {
        CreateProductRequest request = new CreateProductRequest(
                "Mechanical Keyboard",
                new BigDecimal("129.99"),
                "RGB hot-swappable keyboard"
        );
        Product savedProduct = Product.builder()
                .id(1L)
                .name("Mechanical Keyboard")
                .price(new BigDecimal("129.99"))
                .description("RGB hot-swappable keyboard")
                .build();

        when(productRepository.save(any(Product.class))).thenReturn(savedProduct);

        ProductResponse response = productService.createProduct(request);

        ArgumentCaptor<Product> productCaptor = ArgumentCaptor.forClass(Product.class);
        verify(productRepository).save(productCaptor.capture());

        Product captured = productCaptor.getValue();
        assertThat(captured.getId()).isNull();
        assertThat(captured.getName()).isEqualTo("Mechanical Keyboard");
        assertThat(captured.getPrice()).isEqualByComparingTo("129.99");
        assertThat(captured.getDescription()).isEqualTo("RGB hot-swappable keyboard");

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.name()).isEqualTo("Mechanical Keyboard");
        assertThat(response.price()).isEqualByComparingTo("129.99");
        assertThat(response.description()).isEqualTo("RGB hot-swappable keyboard");
    }

    @Test
    void createProduct_whenRequestIsNull_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> productService.createProduct(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be null");

        verifyNoInteractions(productRepository);
    }

    @Test
    void getProducts_shouldRequestTenItemsPerPageSortedById() {
        List<Product> products = List.of(
                Product.builder().id(1L).name("Item 1").price(new BigDecimal("10.00")).description("Desc 1").build(),
                Product.builder().id(2L).name("Item 2").price(new BigDecimal("20.00")).description("Desc 2").build()
        );
        Pageable expectedPageable = PageRequest.of(1, ProductService.DEFAULT_PAGE_SIZE, Sort.by(Sort.Direction.ASC, "id"));
        Page<Product> productPage = new PageImpl<>(products, expectedPageable, 12);

        when(productRepository.findAll(expectedPageable)).thenReturn(productPage);

        PageResponse<ProductResponse> response = productService.getProducts(1);

        verify(productRepository).findAll(expectedPageable);
        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(10);
        assertThat(response.totalElements()).isEqualTo(12L);
        assertThat(response.totalPages()).isEqualTo(2);
        assertThat(response.first()).isFalse();
        assertThat(response.last()).isTrue();
        assertThat(response.content()).hasSize(2);
        assertThat(response.content().get(0).id()).isEqualTo(1L);
        assertThat(response.content().get(1).name()).isEqualTo("Item 2");
    }

    @Test
    void getProducts_whenPageIsNegative_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> productService.getProducts(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Page index");

        verifyNoInteractions(productRepository);
    }

    @Test
    void getProductById_whenProductAndInventoryExist_shouldReturnComposedDetail() {
        Product product = Product.builder()
                .id(1L)
                .name("Mechanical Keyboard")
                .price(new BigDecimal("129.99"))
                .description("RGB hot-swappable keyboard")
                .build();

        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(inventoryClient.getQuantityByProductId(1L)).thenReturn(new InventoryQuantityResponse(1L, 15));

        ProductDetailResponse response = productService.getProductById(1L);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.name()).isEqualTo("Mechanical Keyboard");
        assertThat(response.price()).isEqualByComparingTo("129.99");
        assertThat(response.description()).isEqualTo("RGB hot-swappable keyboard");
        assertThat(response.quantity()).isEqualTo(15);
        verify(productRepository).findById(1L);
        verify(inventoryClient).getQuantityByProductId(1L);
    }

    @Test
    void getProductById_whenInventoryNotFound_shouldFallbackQuantityToZero() {
        Product product = Product.builder()
                .id(1L)
                .name("Mouse")
                .price(new BigDecimal("49.00"))
                .description("Wireless")
                .build();

        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(inventoryClient.getQuantityByProductId(1L))
                .thenThrow(feignException(404, "Not Found"));

        ProductDetailResponse response = productService.getProductById(1L);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.quantity()).isZero();
        verify(inventoryClient).getQuantityByProductId(1L);
    }

    @Test
    void getProductById_whenInventoryServiceFails_shouldThrowInventoryServiceUnavailableException() {
        Product product = Product.builder()
                .id(1L)
                .name("Mouse")
                .price(new BigDecimal("49.00"))
                .description("Wireless")
                .build();

        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(inventoryClient.getQuantityByProductId(1L))
                .thenThrow(feignException(503, "Service Unavailable"));

        assertThatThrownBy(() -> productService.getProductById(1L))
                .isInstanceOf(InventoryServiceUnavailableException.class)
                .hasMessageContaining("1");
    }

    @Test
    void getProductById_whenProductMissing_shouldThrowProductNotFoundException() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getProductById(99L))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("99");

        verifyNoInteractions(inventoryClient);
    }

    @Test
    void getProductById_whenIdInvalid_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> productService.getProductById(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");

        assertThatThrownBy(() -> productService.getProductById(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");

        verifyNoInteractions(productRepository, inventoryClient);
    }

    private FeignException feignException(int status, String reason) {
        Request request = Request.create(
                Request.HttpMethod.GET,
                "http://localhost:8082/api/inventory/1/quantity",
                Map.of(),
                null,
                StandardCharsets.UTF_8,
                new RequestTemplate()
        );
        return FeignException.errorStatus(
                "InventoryClient#getQuantityByProductId(Long)",
                feign.Response.builder()
                        .status(status)
                        .reason(reason)
                        .request(request)
                        .headers(Map.of())
                        .build()
        );
    }
}
