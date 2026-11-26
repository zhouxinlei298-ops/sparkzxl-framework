package com.github.sparkzxl.core.context;

import com.github.sparkzxl.spi.Join;
import com.github.sparkzxl.spi.context.ContextContributor;
import com.github.sparkzxl.spi.context.ContextScope;
import com.github.sparkzxl.spi.context.ContextSnapshot;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

/**
 * OTel Context 线程传播 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Join
public class OtelContextContributor implements ContextContributor {

    @Override
    public int order() {
        return -100;
    }

    @Override
    public ContextSnapshot.Part capture() {
        return ContextSnapshot.Part.of(OtelContextContributor.class.getName(), order(), Context.current());
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        if (part == null || !(part.getValue() instanceof Context)) {
            return ContextScope.empty();
        }
        Scope otelScope = ((Context) part.getValue()).makeCurrent();
        return new ContextScope(java.util.Collections.singletonList(otelScope));
    }
}
