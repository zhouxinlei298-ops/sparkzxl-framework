package com.github.sparkzxl.feign.interceptor;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Feign 扩展传播头注册表，供 HTTP RPC contributor 读取。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
public final class FeignHeaderPropagation {

    private static final Set<String> HEADERS = new LinkedHashSet<>();

    private FeignHeaderPropagation() {
    }

    public static void register(Iterable<String> headers) {
        if (headers == null) {
            return;
        }
        synchronized (HEADERS) {
            for (String header : headers) {
                if (header != null && !header.trim().isEmpty()) {
                    HEADERS.add(header);
                }
            }
        }
    }

    public static Set<String> getHeaders() {
        synchronized (HEADERS) {
            return new LinkedHashSet<>(HEADERS);
        }
    }
}
