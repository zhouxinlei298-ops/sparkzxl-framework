package com.github.sparkzxl.spi.context;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 不可变的线程上下文快照。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
public final class ContextSnapshot {

    private static final ContextSnapshot EMPTY = new ContextSnapshot(Collections.emptyMap());

    private final Map<String, Part> parts;

    private ContextSnapshot(Map<String, Part> parts) {
        this.parts = Collections.unmodifiableMap(parts);
    }

    public static ContextSnapshot empty() {
        return EMPTY;
    }

    static ContextSnapshot of(Map<String, Part> parts) {
        return new ContextSnapshot(parts);
    }

    public Map<String, Part> getParts() {
        return parts;
    }

    List<Part> orderedParts() {
        return parts.values().stream()
                .sorted(Comparator.comparingInt(Part::getOrder))
                .collect(Collectors.toList());
    }

    /**
     * 单个 contributor 的不可变快照分片。
     */
    public static final class Part {

        private static final Part EMPTY = new Part("", -1, null);

        private final String name;
        private final int order;
        private final Object value;

        private Part(String name, int order, Object value) {
            this.name = name;
            this.order = order;
            this.value = value;
        }

        public static Part empty() {
            return EMPTY;
        }

        public static Part of(String name, int order, Object value) {
            return new Part(name, order, value);
        }

        public String getName() {
            return name;
        }

        public int getOrder() {
            return order;
        }

        public Object getValue() {
            return value;
        }
    }
}
