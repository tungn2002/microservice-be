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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    public static final int DEFAULT_PAGE_SIZE = 10;

    private final ProductRepository productRepository;
    private final InventoryClient inventoryClient;

    @Transactional
    public ProductResponse createProduct(CreateProductRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("CreateProductRequest must not be null");
        }

        Product product = Product.builder()
                .name(request.name().trim())
                .price(request.price())
                .description(request.description())
                .build();

        Product savedProduct = productRepository.save(product);
        return ProductResponse.from(savedProduct);
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> getProducts(int page) {
        if (page < 0) {
            throw new IllegalArgumentException("Page index must not be less than zero");
        }

        Pageable pageable = PageRequest.of(page, DEFAULT_PAGE_SIZE, Sort.by(Sort.Direction.ASC, "id"));
        Page<ProductResponse> productPage = productRepository.findAll(pageable)
                .map(ProductResponse::from);
        return PageResponse.from(productPage);
    }

    /**
     * Composes product details with stock quantity fetched from inventory-service.
     * Kept non-transactional so the DB connection is not held during the remote HTTP call.
     */
    public ProductDetailResponse getProductById(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("Product ID must be a positive number");
        }

        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found with id: " + id));

        Integer quantity = fetchProductQuantity(id);
        return ProductDetailResponse.from(product, quantity);
    }

    private Integer fetchProductQuantity(Long productId) {
        try {
            InventoryQuantityResponse response = inventoryClient.getQuantityByProductId(productId);
            return response != null && response.quantity() != null ? response.quantity() : 0;
        } catch (FeignException.NotFound ex) {
            log.warn("Inventory record not found for productId: {}, defaulting quantity to 0", productId);
            return 0;
        } catch (FeignException ex) {
            log.error("Failed to fetch quantity from inventory-service for productId: {}, status: {}",
                    productId, ex.status(), ex);
            throw new InventoryServiceUnavailableException(
                    "Inventory service is unavailable for productId: " + productId, ex);
        }
    }
}
