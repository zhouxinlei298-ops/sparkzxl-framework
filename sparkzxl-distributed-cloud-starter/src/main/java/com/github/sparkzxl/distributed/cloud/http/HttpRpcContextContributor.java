package com.github.sparkzxl.distributed.cloud.http;

import com.github.sparkzxl.core.context.RpcContextHeaders;
import com.github.sparkzxl.core.context.RequestContextHelper;
import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.core.util.HttpRequestUtils;
import com.github.sparkzxl.core.spring.SpringContextUtils;
import com.github.sparkzxl.feign.interceptor.FeignHeaderPropagation;
import com.github.sparkzxl.spi.Join;
import com.github.sparkzxl.spi.context.RpcContextContributor;

import jakarta.servlet.http.HttpServletRequest;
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
@Join
public class HttpRpcContextContributor implements RpcContextContributor {

    @Override
    public int order() {
        return 0;
    }

    @Override
    public Map<String, String> serialize() {
        Map<String, String> payload = new LinkedHashMap<>();
        Set<String> propagateHeaders = new LinkedHashSet<>(
                RpcContextHeaders.resolve(SpringContextUtils.getPropertyOrNull(RpcContextHeaders.PROPERTY)));
        // feign.interceptor.header-list 扩展头（FeignHeaderPropagation 注册表）
        propagateHeaders.addAll(FeignHeaderPropagation.getHeaders());
        HttpServletRequest request = RequestContextHelper.getHttpServletRequestOrNull();
        for (String headerName : propagateHeaders) {
            String value = request == null ? null : HttpRequestUtils.getHeader(request, headerName);
            if (value == null || value.trim().isEmpty()) {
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
