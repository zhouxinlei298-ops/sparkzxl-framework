package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.ExtensionLoader;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 线程上下文统一传播器。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Slf4j
public final class ContextPropagation {

    private static final List<ContextContributor> CONTRIBUTORS = loadContributors();

    private ContextPropagation() {
    }

    public static ContextSnapshot captureAll() {
        Map<String, ContextSnapshot.Part> parts = new LinkedHashMap<>();
        for (ContextContributor contributor : CONTRIBUTORS) {
            try {
                ContextSnapshot.Part part = contributor.capture();
                parts.put(contributor.getClass().getName(), part == null ? ContextSnapshot.Part.empty() : part);
            } catch (Exception e) {
                log.warn("Capture context failed, contributor={}", contributor.getClass().getName(), e);
            }
        }
        return ContextSnapshot.of(parts);
    }

    public static ContextScope open(ContextSnapshot snapshot) {
        if (snapshot == null) {
            return ContextScope.empty();
        }
        List<AutoCloseable> scopes = new ArrayList<>();
        for (ContextSnapshot.Part part : snapshot.orderedParts()) {
            try {
                ContextScope scope = restorePart(part);
                if (scope != null) {
                    scopes.add(scope);
                }
            } catch (Exception e) {
                log.warn("Restore context failed, part={}", part.getName(), e);
                closeQuietly(scopes);
                return ContextScope.empty();
            }
        }
        return new ContextScope(scopes);
    }

    public static Runnable wrap(Runnable runnable) {
        ContextSnapshot snapshot = captureAll();
        return () -> {
            try (ContextScope ignored = open(snapshot)) {
                runnable.run();
            }
        };
    }

    public static <T> Supplier<T> wrap(Supplier<T> supplier) {
        ContextSnapshot snapshot = captureAll();
        return () -> {
            try (ContextScope ignored = open(snapshot)) {
                return supplier.get();
            }
        };
    }

    public static <T> Callable<T> wrap(Callable<T> callable) {
        ContextSnapshot snapshot = captureAll();
        return () -> {
            try (ContextScope ignored = open(snapshot)) {
                return callable.call();
            }
        };
    }

    public static <T, R> Function<T, R> wrapFunction(Function<T, R> function) {
        ContextSnapshot snapshot = captureAll();
        return value -> {
            try (ContextScope ignored = open(snapshot)) {
                return function.apply(value);
            }
        };
    }

    private static ContextScope restorePart(ContextSnapshot.Part part) {
        for (ContextContributor contributor : CONTRIBUTORS) {
            if (contributor.getClass().getName().equals(part.getName())) {
                return contributor.restore(part);
            }
        }
        return ContextScope.empty();
    }

    private static List<ContextContributor> loadContributors() {
        List<ContextContributor> contributors = new ArrayList<>(
                ExtensionLoader.getExtensionLoader(ContextContributor.class).getJoins());
        contributors.sort(Comparator.comparingInt(ContextContributor::order));
        contributors.forEach(contributor -> log.info(
                "Registered ContextContributor, class={}, order={}",
                contributor.getClass().getName(), contributor.order()));
        return contributors;
    }

    private static void closeQuietly(List<AutoCloseable> scopes) {
        for (int i = scopes.size() - 1; i >= 0; i--) {
            try {
                scopes.get(i).close();
            } catch (Exception e) {
                log.debug("Close context scope failed", e);
            }
        }
        scopes.clear();
    }
}
