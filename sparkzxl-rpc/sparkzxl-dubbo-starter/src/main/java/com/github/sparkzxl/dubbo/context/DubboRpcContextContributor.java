package com.github.sparkzxl.dubbo.context;

import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.core.context.RpcContextHeaders;
import com.github.sparkzxl.core.spring.SpringContextUtils;
import com.github.sparkzxl.spi.Join;
import com.github.sparkzxl.spi.context.RpcContextContributor;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Dubbo 业务上下文跨进程 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Join
public class DubboRpcContextContributor implements RpcContextContributor {

    @Override
    public int order() {
        return 0;
    }

    @Override
    public Map<String, String> serialize() {
        Map<String, Object> localMap = RequestLocalContextHolder.getLocalMap();
        Map<String, String> payload = new java.util.LinkedHashMap<>();
        Set<String> headers = RpcContextHeaders.resolve(
                SpringContextUtils.getPropertyOrNull(RpcContextHeaders.PROPERTY)
        );
        headers.forEach(headerName -> {
            String value = RequestLocalContextHolder.get(headerName);
            if (value != null && !value.trim().isEmpty()) {
                payload.put(headerName, value);
            }
        });
        return payload;
    }

    @Override
    public void deserialize(Map<String, String> payload) {
        Set<String> headers = RpcContextHeaders.resolve(
                SpringContextUtils.getPropertyOrNull(RpcContextHeaders.PROPERTY)
        );
        headers.forEach(headerName -> {
            String value = payload.get(headerName);
            if (value != null) {
                RequestLocalContextHolder.set(headerName, value);
            }
        });
    }
}
