package com.lmtung.product_service.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class AsyncConfig {

    @Bean(name = "inventoryExecutor", destroyMethod = "close")
    public ExecutorService inventoryExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
