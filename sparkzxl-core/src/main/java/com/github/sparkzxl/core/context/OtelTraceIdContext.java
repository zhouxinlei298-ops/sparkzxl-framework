package com.github.sparkzxl.core.context;

import io.opentelemetry.api.trace.Span;

/**
 * OTel trace id 只读上下文。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
public class OtelTraceIdContext implements TraceIdContext {

    @Override
    public String getTraceId() {
        Span span = Span.current();
        return span.getSpanContext().isValid() ? span.getSpanContext().getTraceId() : null;
    }

    @Override
    public String getSpanId() {
        Span span = Span.current();
        return span.getSpanContext().isValid() ? span.getSpanContext().getSpanId() : null;
    }

    @Override
    public String type() {
        return Span.current().getSpanContext().isValid() ? "otel" : "none";
    }
}
