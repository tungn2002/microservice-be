package com.lmtung.api_gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "spring.reactor.context-propagation=auto",
                "management.tracing.sampling.probability=1.0"
        }
)
@AutoConfigureTracing
class GatewayTracingIntegrationTest {

    private static final String TEST_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String TEST_PARENT_SPAN_ID = "00f067aa0ba902b7";
    private static final String INCOMING_TRACEPARENT = "00-" + TEST_TRACE_ID + "-" + TEST_PARENT_SPAN_ID + "-01";

    private static HttpServer downstreamStubServer;
    private static final List<String> capturedTraceparents = new CopyOnWriteArrayList<>();

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void registerDownstreamRoute(DynamicPropertyRegistry registry) throws IOException {
        if (downstreamStubServer == null) {
            downstreamStubServer = HttpServer.create(new InetSocketAddress(0), 0);
            downstreamStubServer.createContext("/api/products/", exchange -> {
                String traceparent = exchange.getRequestHeaders().getFirst("traceparent");
                if (traceparent != null) {
                    capturedTraceparents.add(traceparent);
                }
                byte[] body = "{\"id\":1}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            });
            downstreamStubServer.start();
        }
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "product-service-tracing-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri",
                () -> "http://localhost:" + downstreamStubServer.getAddress().getPort());
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/api/products/**");
    }

    @AfterAll
    static void stopStubServer() {
        if (downstreamStubServer != null) {
            downstreamStubServer.stop(0);
            downstreamStubServer = null;
        }
    }

    @BeforeEach
    void setUp() {
        capturedTraceparents.clear();
    }

    @Test
    void gateway_shouldGenerateAndForwardTraceparentWhenMissing() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/products/1"))
                .GET()
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(capturedTraceparents).hasSize(1);
        String[] parts = capturedTraceparents.getFirst().split("-");
        assertThat(parts).hasSize(4);
        assertThat(parts[1]).hasSize(32);
    }

    @Test
    void gateway_shouldPreserveTraceIdWhenIncomingTraceparentPresent() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/products/1"))
                .header("traceparent", INCOMING_TRACEPARENT)
                .GET()
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(capturedTraceparents).hasSize(1);
        String[] parts = capturedTraceparents.getFirst().split("-");
        assertThat(parts).hasSize(4);
        assertThat(parts[1]).isEqualTo(TEST_TRACE_ID);
        assertThat(parts[2]).isNotEqualTo(TEST_PARENT_SPAN_ID);
    }
}
