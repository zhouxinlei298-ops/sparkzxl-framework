package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.SPI;

/**
 * 线程级上下文贡献者契约。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@SPI
public interface ContextContributor {

    /**
     * 恢复顺序。数值越小越先恢复、越后清理。
     *
     * @return order
     */
    int order();

    /**
     * 在提交线程捕获上下文。
     *
     * @return snapshot part
     */
    ContextSnapshot.Part capture();

    /**
     * 在执行线程恢复上下文。
     *
     * @param part snapshot part
     * @return context scope
     */
    ContextScope restore(ContextSnapshot.Part part);
}
