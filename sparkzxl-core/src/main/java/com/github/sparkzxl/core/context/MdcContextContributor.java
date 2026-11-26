package com.github.sparkzxl.core.context;

import com.github.sparkzxl.spi.context.ContextContributor;
import com.github.sparkzxl.spi.Join;
import com.github.sparkzxl.spi.context.ContextScope;
import com.github.sparkzxl.spi.context.ContextSnapshot;
import org.slf4j.MDC;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * MDC 线程传播 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Join
public class MdcContextContributor implements ContextContributor {

    @Override
    public int order() {
        return 0;
    }

    @Override
    public ContextSnapshot.Part capture() {
        Map<String, String> contextMap = MDC.getCopyOfContextMap();
        return ContextSnapshot.Part.of(MdcContextContributor.class.getName(), order(),
                contextMap == null ? null : Collections.unmodifiableMap(contextMap));
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        Map<String, String> captured = part == null || !(part.getValue() instanceof Map)
                ? null : (Map<String, String>) part.getValue();
        if (captured != null) {
            MDC.setContextMap(captured);
        } else if (previous != null) {
            previous.keySet().forEach(MDC::remove);
        }
        return new ContextScope(Collections.singletonList(() -> {
            if (previous != null) {
                MDC.setContextMap(previous);
            } else {
                Map<String, String> current = MDC.getCopyOfContextMap();
                if (current != null) {
                    current.keySet().forEach(MDC::remove);
                }
            }
        }));
    }
}
