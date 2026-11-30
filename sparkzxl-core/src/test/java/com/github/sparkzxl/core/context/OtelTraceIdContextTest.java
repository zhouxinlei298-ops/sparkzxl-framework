package com.github.sparkzxl.core.context;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OtelTraceIdContextTest {

    @Test
    void invalidSpanHasNoGeneratedId() {
        OtelTraceIdContext context = new OtelTraceIdContext();
        assertNull(context.getTraceId());
        assertNull(context.getSpanId());
        assertFalse(context.isValid());
        assertEquals("none", context.type());
    }

    @Test
    void validSpanExposesTraceAndSpanId() {
        Span span = Span.wrap(SpanContext.create(
                "11111111111111111111111111111111",
                "2222222222222222",
                TraceFlags.getSampled(),
                TraceState.getDefault()));
        try (Scope ignored = Context.root().with(span).makeCurrent()) {
            OtelTraceIdContext context = new OtelTraceIdContext();
            assertEquals("11111111111111111111111111111111", context.getTraceId());
            assertEquals("2222222222222222", context.getSpanId());
            assertTrue(context.isValid());
            assertTrue(context.fromSpan());
            assertEquals("otel", context.type());
        }
    }
}
