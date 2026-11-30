package com.lmtung.product_service.client;

import com.lmtung.product_service.dto.InventoryQuantityResponse;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryGatewayTest {

    @Mock
    private InventoryClient inventoryClient;

    @InjectMocks
    private InventoryGateway inventoryGateway;

    @Test
    void getQuantityByProductId_whenFound_shouldReturnQuantity() {
        when(inventoryClient.getQuantityByProductId(1L)).thenReturn(new InventoryQuantityResponse(1L, 12));

        assertThat(inventoryGateway.getQuantityByProductId(1L)).isEqualTo(12);
    }

    @Test
    void getQuantityByProductId_whenResponseNullOrQuantityNull_shouldReturnZero() {
        when(inventoryClient.getQuantityByProductId(1L)).thenReturn(null);
        assertThat(inventoryGateway.getQuantityByProductId(1L)).isZero();

        when(inventoryClient.getQuantityByProductId(2L)).thenReturn(new InventoryQuantityResponse(2L, null));
        assertThat(inventoryGateway.getQuantityByProductId(2L)).isZero();
    }

    @Test
    void getQuantityByProductId_whenInventoryNotFound_shouldFallbackToZero() {
        when(inventoryClient.getQuantityByProductId(1L)).thenThrow(feignException(404, "Not Found"));

        assertThat(inventoryGateway.getQuantityByProductId(1L)).isZero();
    }

    @Test
    void getQuantityByProductId_whenInventoryFails_shouldPropagateFeignExceptionForCircuitBreaker() {
        when(inventoryClient.getQuantityByProductId(1L)).thenThrow(feignException(503, "Service Unavailable"));

        assertThatThrownBy(() -> inventoryGateway.getQuantityByProductId(1L))
                .isInstanceOf(FeignException.class);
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
