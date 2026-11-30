package com.lmtung.product_service.client;

import com.lmtung.product_service.exception.InventoryServiceTimeoutException;
import com.lmtung.product_service.exception.InventoryServiceUnavailableException;
import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.repository.ProductRepository;
import com.lmtung.product_service.service.ProductService;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "resilience4j.timelimiter.instances.inventoryService.timeout-duration=200ms")
class InventoryGatewayCircuitBreakerTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private TimeLimiterRegistry timeLimiterRegistry;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private ProductRepository productRepository;

    @MockitoBean
    private InventoryClient inventoryClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
        circuitBreakerRegistry.circuitBreaker(InventoryGateway.CIRCUIT_BREAKER_NAME).reset();

        Product product = Product.builder()
                .id(1L)
                .name("Mechanical Keyboard")
                .price(new BigDecimal("129.99"))
                .description("RGB keyboard")
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
    }

    @Test
    void whenInventoryFailsFiveTimes_circuitBreakerShouldOpenAndShortCircuitSixthCall() throws Exception {
        when(inventoryClient.getQuantityByProductId(1L))
                .thenThrow(feignException(503, "Service Unavailable"));

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> productService.getProductById(1L))
                    .isInstanceOf(InventoryServiceUnavailableException.class);
        }

        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(InventoryGateway.CIRCUIT_BREAKER_NAME);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // 6th call should fail fast without invoking InventoryClient
        assertThatThrownBy(() -> productService.getProductById(1L))
                .isInstanceOf(InventoryServiceUnavailableException.class);

        verify(inventoryClient, times(5)).getQuantityByProductId(1L);

        mockMvc.perform(get("/actuator/circuitbreakers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.circuitBreakers.inventoryService.state").value("OPEN"));
    }

    @Test
    void whenInventoryTimesOutFiveTimes_circuitBreakerShouldOpenAndShortCircuitSixthCall() throws Exception {
        when(inventoryClient.getQuantityByProductId(1L)).thenAnswer(invocation -> {
            Thread.sleep(500);
            return null;
        });

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> productService.getProductById(1L))
                    .isInstanceOf(InventoryServiceTimeoutException.class);
        }

        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(InventoryGateway.CIRCUIT_BREAKER_NAME);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // 6th call should fail fast with InventoryServiceUnavailableException (circuit OPEN) without waiting
        assertThatThrownBy(() -> productService.getProductById(1L))
                .isInstanceOf(InventoryServiceUnavailableException.class);

        verify(inventoryClient, times(5)).getQuantityByProductId(1L);

        assertThat(timeLimiterRegistry.timeLimiter(InventoryGateway.CIRCUIT_BREAKER_NAME)
                .getTimeLimiterConfig().getTimeoutDuration().toMillis()).isEqualTo(200L);

        mockMvc.perform(get("/actuator/timelimiters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeLimiters[0]").value("inventoryService"));

        mockMvc.perform(get("/actuator/timelimiterevents/inventoryService"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeLimiterEvents[*].type").value(hasItem("TIMEOUT")));
    }

    @Test
    void whenInventoryReturns404FiveTimes_circuitBreakerShouldStayClosedAndFallbackToZero() throws Exception {
        when(inventoryClient.getQuantityByProductId(1L))
                .thenThrow(feignException(404, "Not Found"));

        for (int i = 0; i < 5; i++) {
            assertThat(productService.getProductById(1L).quantity()).isZero();
        }

        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(InventoryGateway.CIRCUIT_BREAKER_NAME);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.circuitBreakers.details.inventoryService.status").value("UP"))
                .andExpect(jsonPath("$.components.circuitBreakers.details.inventoryService.details.state").value("CLOSED"));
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
