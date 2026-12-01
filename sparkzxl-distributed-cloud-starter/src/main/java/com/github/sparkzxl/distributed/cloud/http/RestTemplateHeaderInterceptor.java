package com.github.sparkzxl.distributed.cloud.http;

import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import com.github.sparkzxl.core.context.RequestContextHelper;
import com.github.sparkzxl.core.context.SeataXidSupport;
import com.github.sparkzxl.spi.context.RpcContextPropagation;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * description: 通过 RestTemplate 调用时，传递请求头和线程变量
 *
 * @author zhouxinlei
 */
@AllArgsConstructor
@Slf4j
public class RestTemplateHeaderInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] bytes,
                                        ClientHttpRequestExecution execution) throws IOException {
        Map<String, String> payload = RpcContextPropagation.serializeAll();
        payload.forEach((headerName, headerValue) -> {
            if (StrUtil.isNotEmpty(headerValue)) {
                request.getHeaders().add(headerName, URLUtil.encode(headerValue, StandardCharsets.UTF_8));
            }
        });
        // XID 传播唯一实现（与 Feign 共用；门控 Seata 官方开关 seata.enabled）
        SeataXidSupport.appendXid(request.getHeaders()::add);
        return execution.execute(request, bytes);
    }

}
