package com.github.sparkzxl.feign.interceptor;

import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import com.github.sparkzxl.core.context.SeataXidSupport;
import com.github.sparkzxl.spi.context.RpcContextPropagation;
import feign.RequestInterceptor;
import feign.RequestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * description: feign client 拦截器， 实现将 feign 调用方的 请求头封装到 被调用方的请求头
 *
 * <p>传播头唯一配置源：{@code sparkzxl.context.rpc.headers}（由
 * {@link RpcContextPropagation#serializeAll()} 统一解析，HTTP/Dubbo 共用）。
 * legacy {@code feign.interceptor.header-list} 与 {@code feign.seata.enabled} 键已随
 * FeignProperties 移除，配置后不再被绑定。</p>
 *
 * @author zhouxinlei
 */
public class FeignHeaderRequestInterceptor implements RequestInterceptor {

    @Override
    public void apply(RequestTemplate template) {
        // XID 传播唯一实现（与 RestTemplate 共用；门控 Seata 官方开关 seata.enabled）
        SeataXidSupport.appendXid(template::header);
        Map<String, String> payload = RpcContextPropagation.serializeAll();
        payload.forEach((headerName, headerValue) -> {
            if (StrUtil.isNotEmpty(headerValue)) {
                template.header(headerName, URLUtil.encode(headerValue, StandardCharsets.UTF_8));
            }
        });
    }

}
