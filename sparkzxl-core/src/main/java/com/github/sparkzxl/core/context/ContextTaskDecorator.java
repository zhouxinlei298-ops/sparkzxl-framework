package com.github.sparkzxl.core.context;

import com.github.sparkzxl.spi.context.ContextPropagation;
import com.github.sparkzxl.spi.context.ContextScope;
import com.github.sparkzxl.spi.context.ContextSnapshot;
import org.jetbrains.annotations.NotNull;
import org.springframework.core.task.TaskDecorator;

/**
 * description: 基于 ContextPropagation 复制主线程上下文
 *
 * @author zhouxinlei
 * @since 2025-10-11 09:57:15
 */
public class ContextTaskDecorator implements TaskDecorator {

    @Override
    public @NotNull Runnable decorate(@NotNull Runnable runnable) {
        ContextSnapshot snapshot = ContextPropagation.captureAll();
        return () -> {
            try (ContextScope ignored = ContextPropagation.open(snapshot)) {
                runnable.run();
            }
        };
    }
}
