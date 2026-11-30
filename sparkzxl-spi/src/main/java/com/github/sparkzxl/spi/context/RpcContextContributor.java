package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.SPI;

import java.util.Map;

/**
 * RPC 跨进程上下文贡献者契约。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@SPI
public interface RpcContextContributor {

    /**
     * 序列化合并顺序。
     *
     * @return order
     */
    int order();

    /**
     * 将当前上下文序列化为 header 或 attachment。
     *
     * @return payload
     */
    Map<String, String> serialize();

    /**
     * 将 payload 恢复到当前上下文。
     *
     * @param payload payload
     */
    void deserialize(Map<String, String> payload);
}
