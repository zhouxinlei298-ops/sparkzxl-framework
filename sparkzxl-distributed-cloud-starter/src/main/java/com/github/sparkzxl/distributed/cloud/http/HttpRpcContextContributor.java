package com.github.sparkzxl.distributed.cloud.http;

import com.github.sparkzxl.core.constant.BaseContextConstants;
import com.github.sparkzxl.core.context.RequestContextHelper;
import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.core.util.HttpRequestUtils;
import com.github.sparkzxl.feign.interceptor.FeignHeaderPropagation;
import com.github.sparkzxl.spi.context.RpcContextContributor;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * HTTP 业务上下文跨进程 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
public class HttpRpcContextContributor implements RpcContextContributor {

    private static final Set<String> PROPAGATE_HEADERS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            BaseContextConstants.TENANT_ID,
            BaseContextConstants.JWT_KEY_USER_ID,
            BaseContextConstants.JWT_KEY_ACCOUNT,
            BaseContextConstants.JWT_KEY_NAME,
            BaseContextConstants.VERSION,
            BaseContextConstants.TRACE_ID_HEADER,
            BaseContextConstants.JWT_TOKEN_HEADER,
            "zone",
            "X-Real-IP",
            "X-Forwarded-For"
    )));

    @Override
    public int order() {
        return 0;
    }

    @Override
    public Map<String, String> serialize() {
        Map<String, String> payload = new LinkedHashMap<>();
        HttpServletRequest request = RequestContextHelper.getHttpServletRequestOrNull();
        for (String headerName : PROPAGATE_HEADERS) {
            String value = request == null ? null : HttpRequestUtils.getHeader(request, headerName);
            if (value == null || value.trim().isEmpty()) {
                value = RequestLocalContextHolder.get(headerName);
            }
            if (value != null && !value.trim().isEmpty()) {
                payload.put(headerName, value);
            }
        }
        RequestLocalContextHolder.getLocalMap().forEach((key, value) -> {
            String localValue = cn.hutool.core.convert.Convert.toStr(value);
            if (!key.trim().isEmpty() && localValue != null && !localValue.trim().isEmpty()) {
                payload.put(key, localValue);
            }
        });
        Set<String> extendedPropagateHeaders = FeignHeaderPropagation.getHeaders();
        for (String headerName : extendedPropagateHeaders) {
            String value = request == null ? RequestLocalContextHolder.get(headerName)
                    : HttpRequestUtils.getHeader(request, headerName);
            if ((value == null || value.trim().isEmpty()) && request != null) {
                value = RequestLocalContextHolder.get(headerName);
            }
            if (value != null && !value.trim().isEmpty()) {
                payload.put(headerName, value);
            }
        }
        return payload;
    }

    @Override
    public void deserialize(Map<String, String> payload) {
        // HTTP 入站恢复由宿主 Filter 完成；客户端侧序列化不需要反序列化。
    }
}
