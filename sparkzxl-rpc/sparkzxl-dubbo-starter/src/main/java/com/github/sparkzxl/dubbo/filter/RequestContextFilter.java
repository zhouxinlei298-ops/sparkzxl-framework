package com.github.sparkzxl.dubbo.filter;

import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.spi.context.RpcContextPropagation;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.*;

import java.util.Collections;
import java.util.Map;

/**
 * description: dubbo 上下文传递过滤器
 *
 * @author zhouxinlei
 * @since 2022-08-06 14:21:30
 */
@Slf4j
@Activate(group = {CommonConstants.PROVIDER, CommonConstants.CONSUMER}, order = -2)
public class RequestContextFilter implements Filter, Filter.Listener {

    private final ThreadLocal<String> client = ThreadLocal.withInitial(() -> "");

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        RpcServiceContext context = RpcContext.getServiceContext();
        if (context.isProviderSide()) {
            client.set(CommonConstants.PROVIDER);
            Map<String, Object> attachments = context.getObjectAttachments();
            if (attachments != null && !attachments.isEmpty()) {
                Map<String, String> payload = new java.util.LinkedHashMap<>();
                attachments.forEach((key, value) -> {
                    if (key != null && value != null) {
                        payload.put(key, String.valueOf(value));
                    }
                });
                RpcContextPropagation.deserialize(payload);
            }
        } else if (context.isConsumerSide()) {
            client.set(CommonConstants.CONSUMER);
            Map<String, String> payload = RpcContextPropagation.serializeAll();
            payload.forEach((key, value) -> context.setObjectAttachment(key, value));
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
