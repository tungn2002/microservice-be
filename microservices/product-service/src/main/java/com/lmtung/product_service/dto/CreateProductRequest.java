package com.lmtung.product_service.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record CreateProductRequest(
        @NotBlank(message = "Product name must not be blank")
        String name,

        @NotNull(message = "Product price must not be null")
        @DecimalMin(value = "0.0", inclusive = true, message = "Product price must be non-negative")
        BigDecimal price,

        String description
) {
}
