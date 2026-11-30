package com.lmtung.product_service.service;

import com.lmtung.product_service.client.InventoryGateway;
import com.lmtung.product_service.dto.CreateProductRequest;
import com.lmtung.product_service.dto.PageResponse;
import com.lmtung.product_service.dto.ProductDetailResponse;
import com.lmtung.product_service.dto.ProductResponse;
import com.lmtung.product_service.exception.ProductNotFoundException;
import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductService {

    public static final int DEFAULT_PAGE_SIZE = 10;

    private final ProductRepository productRepository;
    private final InventoryGateway inventoryGateway;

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
     * Composes product details with stock quantity fetched through InventoryGateway.
     * Kept non-transactional so the DB connection is not held during the remote HTTP call.
     */
    public ProductDetailResponse getProductById(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("Product ID must be a positive number");
        }

        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found with id: " + id));

        Integer quantity = inventoryGateway.getQuantityByProductId(id);
        return ProductDetailResponse.from(product, quantity);
    }
}
