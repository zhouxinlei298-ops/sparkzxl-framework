package com.github.sparkzxl.feign.interceptor;

import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import com.github.sparkzxl.core.constant.BaseContextConstants;
import com.github.sparkzxl.core.context.TraceIdContext;
import com.github.sparkzxl.spi.context.RpcContextPropagation;
import com.github.sparkzxl.feign.properties.FeignProperties;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.apache.seata.core.context.RootContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * description: feign client 拦截器， 实现将 feign 调用方的 请求头封装到 被调用方的请求头
 *
 * @author zhouxinlei
 */
@Slf4j
public class FeignHeaderRequestInterceptor implements RequestInterceptor {

    private FeignProperties feignProperties;

    public FeignHeaderRequestInterceptor() {
    }

    @Autowired
    public void setFeignProperties(FeignProperties feignProperties) {
        this.feignProperties = feignProperties;
        warnDeprecatedHeaderList(feignProperties.getInterceptor().getHeaderList());
    }

    @Override
    public void apply(RequestTemplate template) {
        if (feignProperties.getSeata().isEnabled()) {
            String xid = RootContext.getXID();
            log.debug("Feign拦截器加载，当前XID：{}", xid);
            if (StrUtil.isNotEmpty(xid)) {
                template.header(RootContext.KEY_XID, xid);
            }
        }
        Map<String, String> payload = RpcContextPropagation.serializeAll();
        payload.forEach((headerName, headerValue) -> {
            if (StrUtil.isNotEmpty(headerValue)) {
                template.header(headerName, URLUtil.encode(headerValue, StandardCharsets.UTF_8));
            }
        });
    }

    private void warnDeprecatedHeaderList(java.util.List<String> headerList) {
        if (headerList == null) {
            return;
        }
        for (String header : headerList) {
            if (StrUtil.isNotEmpty(header)
                    && !com.github.sparkzxl.core.context.RpcContextHeaders.defaults().contains(header.trim())) {
                log.warn("feign.interceptor.header-list 已废弃且不再生效，请将传播头 {} 迁移至配置项 {}（HTTP/Dubbo 共用）",
                        header.trim(), com.github.sparkzxl.core.context.RpcContextHeaders.PROPERTY);
            }
        }
    }

}
