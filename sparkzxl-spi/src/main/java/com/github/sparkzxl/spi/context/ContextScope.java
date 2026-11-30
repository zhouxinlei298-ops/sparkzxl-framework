package com.github.sparkzxl.spi.context;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;

/**
 * 线程上下文恢复作用域，关闭时逆序清理。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Slf4j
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
                log.debug("Close context scope failed", e);
            }
        }
    }
}
