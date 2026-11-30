package com.lmtung.product_service.config;

import com.lmtung.product_service.client.InventoryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableFeignClients(basePackageClasses = InventoryClient.class)
public class FeignConfig {
}
