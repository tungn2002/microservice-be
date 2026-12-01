package com.lmtung.product_service.config;

import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Seeds initial catalog products on startup only when the products table is empty.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class ProductDataSeeder implements ApplicationRunner {

    private final ProductRepository productRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        long existingCount = productRepository.count();
        if (existingCount > 0) {
            log.info("Skipping product-service DB seed: {} existing record(s) found", existingCount);
            return;
        }

        List<Product> products = List.of(
                Product.builder().name("iPhone 16 Pro").price(new BigDecimal("999.00")).description("Apple flagship smartphone 256GB").build(),
                Product.builder().name("MacBook Pro 14 M4").price(new BigDecimal("1999.00")).description("14-inch Liquid Retina XDR, 16GB RAM").build(),
                Product.builder().name("AirPods Pro 2").price(new BigDecimal("249.00")).description("Active Noise Cancelling wireless earbuds").build(),
                Product.builder().name("iPad Air M2").price(new BigDecimal("599.00")).description("11-inch Wi-Fi tablet 128GB").build(),
                Product.builder().name("Apple Watch Series 10").price(new BigDecimal("399.00")).description("GPS smartwatch 46mm").build()
        );

        productRepository.saveAll(products);
        log.info("Seeded {} initial products into product_service DB", products.size());
    }
}
