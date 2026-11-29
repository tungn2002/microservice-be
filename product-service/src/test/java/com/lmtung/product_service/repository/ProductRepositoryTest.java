package com.lmtung.product_service.repository;

import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.service.ProductService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class ProductRepositoryTest {

    @Autowired
    private ProductRepository productRepository;

    @Test
    void findAll_shouldPaginateTenProductsPerPage() {
        List<Product> products = IntStream.rangeClosed(1, 15)
                .mapToObj(i -> Product.builder()
                        .name("Product " + i)
                        .price(BigDecimal.valueOf(i * 10L))
                        .description("Description " + i)
                        .build())
                .toList();
        productRepository.saveAll(products);

        Page<Product> firstPage = productRepository.findAll(
                PageRequest.of(0, ProductService.DEFAULT_PAGE_SIZE, Sort.by(Sort.Direction.ASC, "id"))
        );
        Page<Product> secondPage = productRepository.findAll(
                PageRequest.of(1, ProductService.DEFAULT_PAGE_SIZE, Sort.by(Sort.Direction.ASC, "id"))
        );

        assertThat(firstPage.getContent()).hasSize(10);
        assertThat(firstPage.getTotalElements()).isEqualTo(15);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.isFirst()).isTrue();
        assertThat(firstPage.isLast()).isFalse();

        assertThat(secondPage.getContent()).hasSize(5);
        assertThat(secondPage.isFirst()).isFalse();
        assertThat(secondPage.isLast()).isTrue();
    }
}
