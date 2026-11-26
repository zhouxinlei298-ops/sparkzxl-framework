package com.github.sparkzxl.dubbo.context;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.spi.context.RpcContextContributor;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Dubbo 业务上下文跨进程 contributor。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
public class DubboRpcContextContributor implements RpcContextContributor {

    public static final String REQUEST_LOCAL_CONTEXT = "request-local-context";

    @Override
    public int order() {
        return 0;
    }

    @Override
    public Map<String, String> serialize() {
        Map<String, Object> localMap = RequestLocalContextHolder.getLocalMap();
        if (localMap.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.singletonMap(REQUEST_LOCAL_CONTEXT, JSONUtil.toJsonStr(localMap));
    }

    @Override
    public void deserialize(Map<String, String> payload) {
        String value = payload.get(REQUEST_LOCAL_CONTEXT);
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        JSONObject jsonObject = JSONUtil.parseObj(value);
        Map<String, Object> localMap = new HashMap<>(jsonObject);
        RequestLocalContextHolder.setLocalMap(localMap);
    }
}
