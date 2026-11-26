package com.github.sparkzxl.distributed.cloud.http;

import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import com.github.sparkzxl.core.context.TraceIdContext;
import com.github.sparkzxl.core.context.RequestContextHelper;
import com.github.sparkzxl.core.spring.SpringContextUtils;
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
        addLegacyTraceId(request.getHeaders());
        return execution.execute(request, bytes);
    }

    private void addLegacyTraceId(org.springframework.http.HttpHeaders headers) {
        TraceIdContext traceIdContext = SpringContextUtils.getTraceIdContext();
        if (traceIdContext != null && !traceIdContext.fromSpan()) {
            String traceId = traceIdContext.getTraceId();
            if (StrUtil.isNotEmpty(traceId)) {
                headers.set(com.github.sparkzxl.core.constant.BaseContextConstants.TRACE_ID_HEADER,
                        URLUtil.encode(traceId, StandardCharsets.UTF_8));
            }
        }
    }
}
