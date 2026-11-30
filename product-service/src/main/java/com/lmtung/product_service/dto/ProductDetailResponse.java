package com.lmtung.product_service.dto;

import com.lmtung.product_service.model.Product;

import java.math.BigDecimal;

public record ProductDetailResponse(
        Long id,
        String name,
        BigDecimal price,
        String description,
        Integer quantity
) {

    public static ProductDetailResponse from(Product product, Integer quantity) {
        return new ProductDetailResponse(
                product.getId(),
                product.getName(),
                product.getPrice(),
                product.getDescription(),
                quantity
        );
    }
}
