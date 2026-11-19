package com.github.sparkzxl.oss.config;

import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.annotation.OSSUpload;
import com.github.sparkzxl.oss.aop.OSSUploadAnnotationAdvisor;
import com.github.sparkzxl.oss.aop.OSSUploadInterceptor;
import com.github.sparkzxl.oss.listener.OssOperationScopeUploadListener;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/**
 * description: oss aop自动配置
 *
 * @author zhouxinlei
 */
@ConditionalOnProperty(name = "oss.enabled", havingValue = "true", matchIfMissing = true)
public class OssAspectAutoConfiguration {

    @Bean
    public OSSUploadInterceptor uploadInterceptor() {
        return new OSSUploadInterceptor();
    }

    @Bean
    public OSSUploadAnnotationAdvisor uploadAnnotationAdvisor(OSSUploadInterceptor uploadInterceptor) {
        return new OSSUploadAnnotationAdvisor(uploadInterceptor, OSSUpload.class, Ordered.HIGHEST_PRECEDENCE);
    }

    /**
     * 注册显式操作域上传监听器，{@code @OSSUpload} 默认监听器即该实现：
     * 方法边界自动建立并关闭操作域，存量宿主零改造平滑迁移。
     *
     * @param ossTemplate OSS 操作模板
     * @param ossDefaultClientResolver 默认客户端标识解析器
     * @return 显式操作域上传监听器
     */
    @Bean
    @ConditionalOnMissingBean(OssOperationScopeUploadListener.class)
    public OssOperationScopeUploadListener ossOperationScopeUploadListener(
            OssTemplate ossTemplate, OssDefaultClientResolver ossDefaultClientResolver) {
        return new OssOperationScopeUploadListener(ossTemplate, ossDefaultClientResolver);
    }
}
