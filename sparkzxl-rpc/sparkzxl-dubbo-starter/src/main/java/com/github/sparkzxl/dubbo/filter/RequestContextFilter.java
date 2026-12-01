package com.github.sparkzxl.dubbo.filter;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.lang.TypeReference;
import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.spi.context.RpcContextPropagation;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * description: dubbo 上下文传递过滤器
 *
 * <p>与 phoenix-dubbo-starter 保持双向 wire 格式一致：
 * <ul>
 *   <li>消费端：逐 header attachment（新格式，RpcContextPropagation 白名单）
 *       + {@code request-local-context} 整包 attachment（兼容旧版 provider）</li>
 *   <li>提供端：逐 header attachment 优先恢复（白名单），
 *       {@code request-local-context} 整包兜底（兼容旧版 consumer）</li>
 * </ul>
 *
 * @author zhouxinlei
 * @since 2022-08-06 14:21:30
 */
@Slf4j
@Activate(group = {CommonConstants.PROVIDER, CommonConstants.CONSUMER}, order = -2)
public class RequestContextFilter implements Filter, Filter.Listener {

    /**
     * 旧版整包上下文 attachment key（sparkzxl / phoenix 旧版本共用的兼容格式）。
     */
    private static final String REQUEST_LOCAL_CONTEXT = "request-local-context";

    private final ThreadLocal<String> client = ThreadLocal.withInitial(() -> "");

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        RpcServiceContext context = RpcContext.getServiceContext();
        if (context.isProviderSide()) {
            client.set(CommonConstants.PROVIDER);
            Map<String, Object> attachments = context.getObjectAttachments();
            Map<String, String> payload = new LinkedHashMap<>();
            if (attachments != null) {
                attachments.forEach((key, value) -> {
                    if (key != null && value != null) {
                        payload.put(key, String.valueOf(value));
                    }
                });
            }
            // 兼容旧格式：整包上下文 attachment，逐 header 新格式优先
            Object legacyContext = context.getObjectAttachment(REQUEST_LOCAL_CONTEXT);
            if (legacyContext != null) {
                Map<String, Object> legacyMap = Convert.convert(new TypeReference<Map<String, Object>>() {
                }, legacyContext);
                if (legacyMap != null) {
                    legacyMap.forEach((key, value) -> {
                        if (key != null && value != null) {
                            payload.putIfAbsent(key, String.valueOf(value));
                        }
                    });
                }
            }
            if (!payload.isEmpty()) {
                RpcContextPropagation.deserialize(payload);
            }
        } else if (context.isConsumerSide()) {
            client.set(CommonConstants.CONSUMER);
            Map<String, String> payload = RpcContextPropagation.serializeAll();
            payload.forEach(context::setObjectAttachment);
            // 兼容旧版 provider（只读整包 attachment）：附带一份整包上下文
            context.setObjectAttachment(REQUEST_LOCAL_CONTEXT, new LinkedHashMap<>(RequestLocalContextHolder.getLocalMap()));
        }
        return invoker.invoke(invocation);
    }

    @Override
    public void onResponse(Result appResponse, Invoker<?> invoker, Invocation invocation) {
        if (CommonConstants.PROVIDER.equalsIgnoreCase(client.get())) {
            RequestLocalContextHolder.remove();
        }
        client.remove();
    }

    @Override
    public void onError(Throwable t, Invoker<?> invoker, Invocation invocation) {
        if (CommonConstants.PROVIDER.equalsIgnoreCase(client.get())) {
            RequestLocalContextHolder.remove();
        }
        client.remove();
    }
}
