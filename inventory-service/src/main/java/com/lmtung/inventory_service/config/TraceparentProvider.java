package com.lmtung.inventory_service.config;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Formats the active Micrometer span context as a W3C traceparent header for outbox propagation.
 */
@Component
@RequiredArgsConstructor
public class TraceparentProvider {

    private final ObjectProvider<Tracer> tracerProvider;

    public String currentTraceparent() {
        Tracer tracer = tracerProvider.getIfAvailable();
        if (tracer == null) {
            return null;
        }
        Span span = tracer.currentSpan();
        if (span == null) {
            return null;
        }
        TraceContext ctx = span.context();
        String traceId = ctx.traceId();
        String spanId = ctx.spanId();
        if (traceId == null || spanId == null) {
            return null;
        }
        String paddedTraceId = traceId.length() == 16 ? "0000000000000000" + traceId : traceId;
        String flags = Boolean.TRUE.equals(ctx.sampled()) ? "01" : "00";
        return "00-" + paddedTraceId + "-" + spanId + "-" + flags;
    }
}
