package com.github.sparkzxl.core.context;

import com.github.sparkzxl.core.constant.BaseContextConstants;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * RPC 业务上下文 header 白名单。
 *
 * <p>OTel Agent 负责传播标准 {@code traceparent}；业务 RPC header 必须显式配置。</p>
 */
public final class RpcContextHeaders {

    public static final String PROPERTY = "sparkzxl.context.rpc.headers";

    private static final Set<String> DEFAULT_HEADERS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            BaseContextConstants.TENANT_ID,
            BaseContextConstants.JWT_KEY_USER_ID,
            BaseContextConstants.JWT_KEY_ACCOUNT,
            BaseContextConstants.JWT_KEY_NAME,
            BaseContextConstants.VERSION,
            BaseContextConstants.JWT_TOKEN_HEADER,
            "zone",
            "X-Real-IP",
            "X-Forwarded-For"
    )));

    private RpcContextHeaders() {
    }

    public static Set<String> defaults() {
        return DEFAULT_HEADERS;
    }

    public static Set<String> resolve(String configuredHeaders) {
        if (configuredHeaders == null || configuredHeaders.trim().isEmpty()) {
            return defaults();
        }
        Set<String> headers = new LinkedHashSet<>();
        for (String headerName : configuredHeaders.split("[,;]")) {
            String normalizedHeader = headerName.trim();
            if (!normalizedHeader.isEmpty() && !isForbidden(normalizedHeader)) {
                headers.add(normalizedHeader);
            }
        }
        return headers;
    }

    public static boolean isForbidden(String headerName) {
        return BaseContextConstants.TRACE_ID_HEADER.equals(headerName)
                || "areaCode".equals(headerName)
                || "x-authorization-oauth".equals(headerName)
                || "x-authorization-tong".equals(headerName)
                || "sourceOrgId".equals(headerName);
    }
}
