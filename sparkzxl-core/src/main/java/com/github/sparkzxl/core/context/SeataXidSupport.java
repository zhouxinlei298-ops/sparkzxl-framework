package com.github.sparkzxl.core.context;

import com.github.sparkzxl.core.spring.SpringContextUtils;

import java.lang.reflect.Method;
import java.util.function.BiConsumer;

/**
 * Seata XID 出站传播的唯一实现（HTTP 客户端：Feign / RestTemplate 共用）。
 *
 * <p>与业务上下文机制 {@link RpcContextHeaders} 解耦：XID 有 bind/unbind 生命周期与事务语义，
 * 不进入业务白名单；门控属性为 Seata 官方开关 {@code seata.enabled}（默认 true，与
 * SeataAutoConfiguration 的 matchIfMissing 语义一致）。</p>
 *
 * <p>通过反射读取 {@code RootContext.getXID()}，未引入 Seata 的服务无任何类加载风险。</p>
 *
 * @author zhouxinlei
 * @since 2026-12-01
 */
public final class SeataXidSupport {

    /** XID 出站传播开关：Seata 官方开关（默认 true，与 Seata 自身启用语义一致）。 */
    public static final String ENABLED_PROPERTY = "seata.enabled";

    /** Seata 标准 XID 头名（{@code RootContext.KEY_XID}）。 */
    public static final String XID_HEADER = "TX_XID";

    private static final String ROOT_CONTEXT_CLASS = "org.apache.seata.core.context.RootContext";

    private static volatile Method getXidMethod;

    private SeataXidSupport() {
    }

    /**
     * 追加 XID 请求头（Feign 与 RestTemplate 共用；门控 {@code seata.enabled}，默认 true）。
     *
     * @param headerSink 头写入回调
     */
    public static void appendXid(BiConsumer<String, String> headerSink) {
        String enabledValue = SpringContextUtils.getPropertyOrNull(ENABLED_PROPERTY);
        boolean enabled = enabledValue == null || Boolean.parseBoolean(enabledValue.trim());
        if (!enabled) {
            return;
        }
        append(headerSink);
    }

    private static void append(BiConsumer<String, String> headerSink) {
        String xid = currentXid();
        if (xid != null && !xid.trim().isEmpty()) {
            headerSink.accept(XID_HEADER, xid);
        }
    }

    private static String currentXid() {
        try {
            Method method = getXidMethod;
            if (method == null) {
                Class<?> rootContext = Class.forName(ROOT_CONTEXT_CLASS);
                method = rootContext.getMethod("getXID");
                getXidMethod = method;
            }
            Object xid = method.invoke(null);
            return xid == null ? null : xid.toString();
        } catch (Throwable ignored) {
            // 未引入 Seata 或版本不含标准 API 时不传播
            return null;
        }
    }
}
