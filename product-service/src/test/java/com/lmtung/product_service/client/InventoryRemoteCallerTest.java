package com.lmtung.product_service.client;

import com.lmtung.product_service.dto.InventoryQuantityResponse;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryRemoteCallerTest {

    @Mock
    private InventoryClient inventoryClient;

    private InventoryRemoteCaller inventoryRemoteCaller;

    @BeforeEach
    void setUp() {
        Executor directExecutor = Runnable::run;
        inventoryRemoteCaller = new InventoryRemoteCaller(inventoryClient, directExecutor);
    }

    @Test
    void getQuantityAsync_whenFound_shouldReturnQuantity() {
        when(inventoryClient.getQuantityByProductId(1L)).thenReturn(new InventoryQuantityResponse(1L, 12));

        assertThat(inventoryRemoteCaller.getQuantityAsync(1L).join()).isEqualTo(12);
    }

    @Test
    void getQuantityAsync_whenResponseOrQuantityNull_shouldReturnZero() {
        when(inventoryClient.getQuantityByProductId(1L)).thenReturn(null);
        assertThat(inventoryRemoteCaller.getQuantityAsync(1L).join()).isZero();

        when(inventoryClient.getQuantityByProductId(2L)).thenReturn(new InventoryQuantityResponse(2L, null));
        assertThat(inventoryRemoteCaller.getQuantityAsync(2L).join()).isZero();
    }

    @Test
    void getQuantityAsync_whenInventoryNotFound_shouldReturnZero() {
        when(inventoryClient.getQuantityByProductId(1L)).thenThrow(feignException(404, "Not Found"));

        assertThat(inventoryRemoteCaller.getQuantityAsync(1L).join()).isZero();
    }

    @Test
    void getQuantityAsync_whenInventoryFails_shouldCompleteExceptionallyWithFeignException() {
        when(inventoryClient.getQuantityByProductId(1L)).thenThrow(feignException(503, "Service Unavailable"));

        assertThatThrownBy(() -> inventoryRemoteCaller.getQuantityAsync(1L).join())
                .isInstanceOf(CompletionException.class)
                .hasCauseInstanceOf(FeignException.class);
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
