package com.github.sparkzxl.datasource.context;

import com.baomidou.dynamic.datasource.toolkit.DynamicDataSourceContextHolder;
import com.github.sparkzxl.spi.Join;
import com.github.sparkzxl.spi.context.ContextContributor;
import com.github.sparkzxl.spi.context.ContextScope;
import com.github.sparkzxl.spi.context.ContextSnapshot;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.Collections;

/**
 * 动态数据源上下文线程传播 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Join
public class DataSourceContextContributor implements ContextContributor {

    private static final MethodHandle PEEK;
    private static final MethodHandle PUSH;
    private static final MethodHandle CLEAR;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            PEEK = lookup.unreflect(DynamicDataSourceContextHolder.class.getMethod("peek"));
            PUSH = lookup.unreflect(DynamicDataSourceContextHolder.class.getMethod("push", String.class));
            CLEAR = lookup.unreflect(DynamicDataSourceContextHolder.class.getMethod("clear"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Initialize DynamicDataSourceContextHolder method handles failed", e);
        }
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public ContextSnapshot.Part capture() {
        try {
            return ContextSnapshot.Part.of(DataSourceContextContributor.class.getName(), order(), PEEK.invoke());
        } catch (Throwable e) {
            throw new IllegalStateException("Capture dynamic datasource context failed", e);
        }
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        if (part == null || !(part.getValue() instanceof String)) {
            return ContextScope.empty();
        }
        try {
            PUSH.invoke(part.getValue());
            return new ContextScope(Collections.singletonList(() -> {
                try {
                    CLEAR.invoke();
                } catch (Throwable e) {
                    throw new IllegalStateException("Cleanup dynamic datasource context failed", e);
                }
            }));
        } catch (Throwable e) {
            throw new IllegalStateException("Restore dynamic datasource context failed", e);
        }
    }
}
