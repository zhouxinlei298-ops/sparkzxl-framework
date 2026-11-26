package com.github.sparkzxl.core.context;

import com.github.sparkzxl.core.spring.SpringContextUtils;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.context.ApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RequestLocalContextHolderTraceIdTest {

    private final ApplicationContext previousContext = SpringContextUtils.getApplicationContext();

    @AfterEach
    void restoreContext() {
        new SpringContextUtils().setApplicationContext(previousContext);
    }

    @Test
    void traceIdIsReadOnlyProjectionOfTraceIdContext() {
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.getBeanFactory().registerSingleton("traceIdContext", new OtelTraceIdContext());
        applicationContext.refresh();
        new SpringContextUtils().setApplicationContext(applicationContext);

        Span span = Span.wrap(SpanContext.create(
                "33333333333333333333333333333333",
                "4444444444444444",
                TraceFlags.getSampled(),
                TraceState.getDefault()));
        try (Scope ignored = Context.root().with(span).makeCurrent()) {
            assertEquals("33333333333333333333333333333333", SpringContextUtils.getTraceId());
            assertEquals(SpringContextUtils.getTraceId(), RequestLocalContextHolder.traceId());
        }
    }
}
