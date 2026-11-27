package com.github.sparkzxl.boot.filter;

import com.github.sparkzxl.core.context.OtelTraceIdContext;
import com.github.sparkzxl.core.spring.SpringContextUtils;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.io.IOException;
import javax.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BootContextFilterTest {

    private final ApplicationContext previousContext = SpringContextUtils.getApplicationContext();
    private final BootContextFilter filter = new BootContextFilter();

    @AfterEach
    void restoreContextAndMdc() {
        new SpringContextUtils().setApplicationContext(previousContext);
        MDC.clear();
    }

    @Test
    void legacyTraceIdIsProjectedWithoutReplacingOtelTraceId() throws IOException, ServletException {
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.getBeanFactory().registerSingleton("traceIdContext", new OtelTraceIdContext());
        applicationContext.refresh();
        new SpringContextUtils().setApplicationContext(applicationContext);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("traceId", "legacy-trace-id");
        request.addHeader("tenantId", "tenant-a");
        MockHttpServletResponse response = new MockHttpServletResponse();

        Span span = Span.wrap(SpanContext.create(
                "11111111111111111111111111111111",
                "2222222222222222",
                TraceFlags.getSampled(),
                TraceState.getDefault()));
        try (Scope ignored = Context.root().with(span).makeCurrent()) {
            filter.doFilter(request, response, (filteredRequest, filteredResponse) -> {
                assertEquals("legacy-trace-id", MDC.get("upstream_trace_id"));
                assertEquals("11111111111111111111111111111111", MDC.get("trace_id"));
                assertEquals("tenant-a", MDC.get("tenantId"));
            });
        }

        assertNull(MDC.get("trace_id"));
        assertNull(MDC.get("upstream_trace_id"));
        assertNull(MDC.get("tenantId"));
    }

    @Test
    void naLegacyTraceIdIsIgnored() throws IOException, ServletException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("traceId", "N/A");
        request.addHeader("tenantId", "tenant-b");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (filteredRequest, filteredResponse) -> {
            assertNull(MDC.get("upstream_trace_id"));
            assertNull(MDC.get("trace_id"));
            assertEquals("tenant-b", MDC.get("tenantId"));
        });

        assertNull(MDC.get("trace_id"));
        assertNull(MDC.get("upstream_trace_id"));
        assertNull(MDC.get("tenantId"));
    }
}
