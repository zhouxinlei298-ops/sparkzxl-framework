package com.github.sparkzxl.spi.context;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;

/**
 * 线程上下文恢复作用域，关闭时逆序清理。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
public final class ContextScope implements AutoCloseable {

    private static final ContextScope EMPTY = new ContextScope();

    private final Deque<AutoCloseable> scopes = new ArrayDeque<>();

    private ContextScope() {
    }

    public ContextScope(Collection<AutoCloseable> scopes) {
        if (scopes != null) {
            this.scopes.addAll(scopes);
        }
    }

    public static ContextScope empty() {
        return EMPTY;
    }

    @Override
    public void close() {
        while (!scopes.isEmpty()) {
            AutoCloseable scope = scopes.pollLast();
            try {
                scope.close();
            } catch (Exception e) {
                // 关闭相互隔离，保证其他 contributor 的清理不被打断。
            }
        }
    }
}
