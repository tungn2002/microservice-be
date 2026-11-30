package com.lmtung.product_service.client;

import com.lmtung.product_service.exception.InventoryServiceTimeoutException;
import com.lmtung.product_service.exception.InventoryServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryGatewayTest {

    @Mock
    private InventoryRemoteCaller inventoryRemoteCaller;

    @InjectMocks
    private InventoryGateway inventoryGateway;

    @Test
    void getQuantityByProductId_whenFutureSucceeds_shouldReturnQuantity() {
        when(inventoryRemoteCaller.getQuantityAsync(1L))
                .thenReturn(CompletableFuture.completedFuture(12));

        assertThat(inventoryGateway.getQuantityByProductId(1L)).isEqualTo(12);
    }

    @Test
    void getQuantityByProductId_whenFutureFailsWithTimeout_shouldUnwrapTimeoutException() {
        when(inventoryRemoteCaller.getQuantityAsync(1L))
                .thenReturn(CompletableFuture.failedFuture(
                        new InventoryServiceTimeoutException("Timed out", new TimeoutException())));

        assertThatThrownBy(() -> inventoryGateway.getQuantityByProductId(1L))
                .isInstanceOf(InventoryServiceTimeoutException.class)
                .hasMessage("Timed out");
    }

    @Test
    void getQuantityByProductId_whenFutureFailsWithUnavailable_shouldUnwrapUnavailableException() {
        when(inventoryRemoteCaller.getQuantityAsync(1L))
                .thenReturn(CompletableFuture.failedFuture(
                        new InventoryServiceUnavailableException("Unavailable", new RuntimeException())));

        assertThatThrownBy(() -> inventoryGateway.getQuantityByProductId(1L))
                .isInstanceOf(InventoryServiceUnavailableException.class)
                .hasMessage("Unavailable");
    }
}
