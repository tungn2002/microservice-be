package com.lmtung.product_service.config;

import io.github.resilience4j.core.ContextAwareScheduledThreadPoolExecutor;
import io.github.resilience4j.core.ContextPropagator;
import io.micrometer.context.ContextExecutorService;
import io.micrometer.context.ContextRegistry;
import io.micrometer.context.ContextSnapshot;
import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.context.integration.Slf4jThreadLocalAccessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Configuration
public class AsyncConfig {

    private static final int RESILIENCE_SCHEDULER_POOL_SIZE = 2;

    private static final ContextSnapshotFactory CONTEXT_SNAPSHOT_FACTORY = ContextSnapshotFactory.builder()
            .contextRegistry(new ContextRegistry()
                    .loadThreadLocalAccessors()
                    .registerThreadLocalAccessor(new Slf4jThreadLocalAccessor()))
            .build();

    /**
     * Wraps the virtual-thread executor so active Observation, tracing, and MDC
     * thread-locals propagate across async boundaries to downstream Feign calls.
     */
    @Bean(name = "inventoryExecutor", destroyMethod = "close")
    public ExecutorService inventoryExecutor() {
        return ContextExecutorService.wrap(
                Executors.newVirtualThreadPerTaskExecutor(),
                CONTEXT_SNAPSHOT_FACTORY::captureAll
        );
    }

    /**
     * Enables Resilience4j Retry and TimeLimiter scheduled tasks to preserve
     * active tracing Observations and MDC across retry attempts.
     */
    @Bean(destroyMethod = "shutdown")
    public ContextAwareScheduledThreadPoolExecutor resilienceContextAwareScheduledExecutor() {
        return ContextAwareScheduledThreadPoolExecutor.newScheduledThreadPool()
                .corePoolSize(RESILIENCE_SCHEDULER_POOL_SIZE)
                .contextPropagators(new MicrometerContextPropagator(CONTEXT_SNAPSHOT_FACTORY))
                .build();
    }

    private static final class MicrometerContextPropagator implements ContextPropagator<ContextSnapshot> {

        private static final ThreadLocal<ContextSnapshot.Scope> ACTIVE_SCOPE = new ThreadLocal<>();

        private final ContextSnapshotFactory snapshotFactory;

        private MicrometerContextPropagator(ContextSnapshotFactory snapshotFactory) {
            this.snapshotFactory = snapshotFactory;
        }

        @Override
        public Supplier<Optional<ContextSnapshot>> retrieve() {
            return () -> Optional.of(snapshotFactory.captureAll());
        }

        @Override
        public Consumer<Optional<ContextSnapshot>> copy() {
            return snapshot -> snapshot.ifPresent(value -> ACTIVE_SCOPE.set(value.setThreadLocals()));
        }

        @Override
        public Consumer<Optional<ContextSnapshot>> clear() {
            return snapshot -> {
                ContextSnapshot.Scope scope = ACTIVE_SCOPE.get();
                if (scope != null) {
                    ACTIVE_SCOPE.remove();
                    scope.close();
                }
            };
        }
    }
}
