package com.lmtung.product_service.config;

import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductDataSeederTest {

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private ProductDataSeeder seeder;

    @Test
    void run_whenDatabaseEmpty_shouldSeedInitialProducts() {
        when(productRepository.count()).thenReturn(0L);

        seeder.run(new DefaultApplicationArguments());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Product>> captor = ArgumentCaptor.forClass(List.class);
        verify(productRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(5);
    }

    @Test
    void run_whenDatabaseAlreadyHasData_shouldSkipSeeding() {
        when(productRepository.count()).thenReturn(3L);

        seeder.run(new DefaultApplicationArguments());

        verify(productRepository, never()).saveAll(anyList());
    }
}
