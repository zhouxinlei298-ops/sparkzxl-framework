package com.github.sparkzxl.core.context;

import com.github.sparkzxl.spi.Join;
import com.github.sparkzxl.spi.context.ContextContributor;
import com.github.sparkzxl.spi.context.ContextScope;
import com.github.sparkzxl.spi.context.ContextSnapshot;

import java.util.Collections;

/**
 * 请求上下文线程传播 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Join
public class RequestContextContributor implements ContextContributor {

    @Override
    public int order() {
        return 10;
    }

    @Override
    public ContextSnapshot.Part capture() {
        return ContextSnapshot.Part.of(RequestContextContributor.class.getName(), order(),
                RequestContextHelper.capture());
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        if (part == null || !(part.getValue() instanceof RequestContextHelper.ContextSnapshot)) {
            return ContextScope.empty();
        }
        RequestContextHelper.restore((RequestContextHelper.ContextSnapshot) part.getValue());
        return new ContextScope(Collections.singletonList(RequestContextHelper::reset));
    }
}
