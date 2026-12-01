package com.lmtung.product_service.client;

import com.lmtung.product_service.model.Product;
import com.lmtung.product_service.repository.ProductRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.cloud.openfeign.micrometer.enabled=true",
                "resilience4j.retry.instances.inventoryService.wait-duration=10ms"
        }
)
@AutoConfigureTracing
class ProductInventoryTracingIntegrationTest {

    private static final String TEST_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String TEST_PARENT_SPAN_ID = "00f067aa0ba902b7";
    private static final String INCOMING_TRACEPARENT = "00-" + TEST_TRACE_ID + "-" + TEST_PARENT_SPAN_ID + "-01";

    private static HttpServer inventoryStubServer;
    private static final List<String> capturedTraceparents = new CopyOnWriteArrayList<>();
    private static final AtomicInteger failFirstAttempts = new AtomicInteger(0);

    @LocalServerPort
    private int port;

    @Autowired
    private ProductRepository productRepository;

    private Long productId;

    @DynamicPropertySource
    static void registerInventoryStubUrl(DynamicPropertyRegistry registry) throws IOException {
        if (inventoryStubServer == null) {
            inventoryStubServer = HttpServer.create(new InetSocketAddress(0), 0);
            inventoryStubServer.createContext("/api/inventory/", exchange -> {
                String traceparent = exchange.getRequestHeaders().getFirst("traceparent");
                if (traceparent != null) {
                    capturedTraceparents.add(traceparent);
                }

                if (failFirstAttempts.getAndDecrement() > 0) {
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }

                byte[] body = "{\"productId\":1,\"quantity\":42}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            });
            inventoryStubServer.start();
        }
        registry.add("spring.cloud.openfeign.client.config.inventory-service.url",
                () -> "http://localhost:" + inventoryStubServer.getAddress().getPort());
    }

    @AfterAll
    static void stopStubServer() {
        if (inventoryStubServer != null) {
            inventoryStubServer.stop(0);
            inventoryStubServer = null;
        }
    }

    @BeforeEach
    void setUp() {
        capturedTraceparents.clear();
        failFirstAttempts.set(0);
        productRepository.deleteAll();
        Product saved = productRepository.save(Product.builder()
                .name("Tracing Test Product")
                .price(new BigDecimal("49.99"))
                .description("Test")
                .build());
        productId = saved.getId();
    }

    @Test
    void getProductById_shouldPropagateTraceparentThroughVirtualThreadAndFeign() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/products/" + productId))
                .header("traceparent", INCOMING_TRACEPARENT)
                .GET()
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"quantity\":42");
        assertThat(capturedTraceparents).hasSize(1);

        String downstreamTraceparent = capturedTraceparents.getFirst();
        String[] parts = downstreamTraceparent.split("-");
        assertThat(parts).hasSize(4);
        assertThat(parts[1]).isEqualTo(TEST_TRACE_ID);
        assertThat(parts[2]).isNotEqualTo(TEST_PARENT_SPAN_ID);
    }

    @Test
    void getProductById_whenFeignRetries_shouldKeepSameTraceIdAcrossAllAttempts() throws Exception {
        failFirstAttempts.set(1);

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/products/" + productId))
                .header("traceparent", INCOMING_TRACEPARENT)
                .GET()
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(capturedTraceparents).hasSize(2);
        assertThat(capturedTraceparents)
                .allSatisfy(tp -> assertThat(tp.split("-")[1]).isEqualTo(TEST_TRACE_ID));
    }
}
