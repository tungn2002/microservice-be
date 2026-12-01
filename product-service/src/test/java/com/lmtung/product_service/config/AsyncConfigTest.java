package com.lmtung.product_service.config;

import io.github.resilience4j.core.ContextAwareScheduledThreadPoolExecutor;
import io.micrometer.observation.Observation;
import io.micrometer.observation.tck.TestObservationRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncConfigTest {

    @Test
    void inventoryExecutor_shouldPropagateObservationAndMdcToVirtualThread() throws Exception {
        AsyncConfig asyncConfig = new AsyncConfig();
        TestObservationRegistry registry = TestObservationRegistry.create();
        Observation observation = Observation.start("test.parent", registry);

        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        MDC.put("spanId", "00f067aa0ba902b7");
        try (Observation.Scope ignored = observation.openScope();
             ExecutorService executor = asyncConfig.inventoryExecutor()) {
            String[] captured = CompletableFuture.supplyAsync(() -> new String[]{
                    String.valueOf(Thread.currentThread().isVirtual()),
                    MDC.get("traceId"),
                    MDC.get("spanId"),
                    registry.getCurrentObservation() != null
                            ? registry.getCurrentObservation().getContext().getName()
                            : null
            }, executor).join();

            assertThat(captured[0]).isEqualTo("true");
            assertThat(captured[1]).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
            assertThat(captured[2]).isEqualTo("00f067aa0ba902b7");
            assertThat(captured[3]).isEqualTo("test.parent");
        } finally {
            observation.stop();
            MDC.clear();
        }
    }

    @Test
    void resilienceContextAwareScheduledExecutor_shouldPropagateObservationAcrossScheduledRetry() throws Exception {
        AsyncConfig asyncConfig = new AsyncConfig();
        TestObservationRegistry registry = TestObservationRegistry.create();
        Observation observation = Observation.start("test.retry.parent", registry);
        ContextAwareScheduledThreadPoolExecutor scheduler = asyncConfig.resilienceContextAwareScheduledExecutor();

        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        try (Observation.Scope ignored = observation.openScope()) {
            String[] captured = scheduler.schedule(() -> new String[]{
                    MDC.get("traceId"),
                    registry.getCurrentObservation() != null
                            ? registry.getCurrentObservation().getContext().getName()
                            : null
            }, 10, TimeUnit.MILLISECONDS).get(2, TimeUnit.SECONDS);

            assertThat(captured[0]).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
            assertThat(captured[1]).isEqualTo("test.retry.parent");
        } finally {
            scheduler.shutdownNow();
            observation.stop();
            MDC.clear();
        }
    }
}
