package com.github.sparkzxl.oss.config;

import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.context.FileUploadContext;
import com.github.sparkzxl.oss.creator.OssClientCreator;
import com.github.sparkzxl.oss.creator.OssClientFactory;
import com.github.sparkzxl.oss.enums.RegisterMode;
import com.github.sparkzxl.oss.executor.OssExecutorFactoryContext;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import com.github.sparkzxl.oss.properties.OssProperties;
import com.github.sparkzxl.oss.provider.FileOssConfigProvider;
import com.github.sparkzxl.oss.provider.JdbcOssConfigProvider;
import com.github.sparkzxl.oss.provider.OssConfigProvider;
import com.github.sparkzxl.oss.provider.RejectingOssConfigProvider;
import com.github.sparkzxl.oss.provider.YamlOssConfigProvider;
import com.github.sparkzxl.oss.support.OssExceptionHandler;
import com.google.common.collect.Lists;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;

/**
 * description: oss自动配置
 *
 * @author zhouxinlei
 */
@ConditionalOnProperty(name = "oss.enabled", havingValue = "true", matchIfMissing = true)
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OssProperties.class)
@Import(OssExceptionHandler.class)
public class OssAutoConfiguration {

    private final OssProperties ossProperties;

    public OssAutoConfiguration(OssProperties ossProperties) {
        this.ossProperties = ossProperties;
        RegisterMode registerMode = ossProperties.getRegister();
        if (ObjectUtils.isEmpty(registerMode)) {
            throw new RuntimeException("store cannot be empty.");
        }
        if (registerMode.equals(RegisterMode.YAML)) {
            if (CollectionUtils.isEmpty(ossProperties.getConfigs())) {
                throw new RuntimeException("In yaml mode, configList cannot be empty.");
            }
        }
    }

    @Bean
    @ConditionalOnMissingBean(YamlOssConfigProvider.class)
    @ConditionalOnProperty(name = "oss.register", havingValue = "yaml")
    public OssConfigProvider yamlOssConfigProvider() {
        return new YamlOssConfigProvider(ossProperties.getConfigs());
    }

    @Bean
    @ConditionalOnMissingBean(JdbcOssConfigProvider.class)
    @ConditionalOnProperty(name = "oss.register", havingValue = "jdbc")
    public OssConfigProvider ossConfigProvider() {
        return new JdbcOssConfigProvider((clientType) -> null, Lists::newArrayList);
    }

    @Bean
    @ConditionalOnMissingBean(FileOssConfigProvider.class)
    @ConditionalOnProperty(name = "oss.register", havingValue = "file")
    public OssConfigProvider fileOssConfigProvider() {
        return new FileOssConfigProvider(ossProperties.getPath());
    }

    @Bean
    @ConditionalOnMissingBean(RejectingOssConfigProvider.class)
    @ConditionalOnProperty(name = "oss.register", havingValue = "none")
    public OssConfigProvider rejectingOssConfigProvider() {
        return new RejectingOssConfigProvider();
    }

    @Bean
    @ConditionalOnMissingBean(OssClientFactory.class)
    public OssClientFactory ossClientFactory(@Autowired(required = false) List<OssClientCreator> ossClientCreators) {
        return new OssClientFactory(ossClientCreators);
    }

    @Bean
    @ConditionalOnMissingBean(OssExecutorFactoryContext.class)
    public OssExecutorFactoryContext ossExecutorFactoryContext(OssConfigProvider configProvider, OssClientFactory ossClientFactory) {
        return new OssExecutorFactoryContext(configProvider, ossClientFactory);
    }

    @Bean
    @ConditionalOnMissingBean(OssTemplate.class)
    public OssTemplate ossTemplate(OssExecutorFactoryContext ossExecutorFactoryContext) {
        OssTemplate ossTemplate = new OssTemplate();
        ossTemplate.setOssProperties(ossProperties);
        ossTemplate.setOssExecutorFactoryContext(ossExecutorFactoryContext);
        return ossTemplate;
    }

    /**
     * 注册默认 OSS 客户端标识解析器。
     *
     * @param ossProperties OSS 启动配置
     * @return 默认客户端标识解析器
     */
    @Bean
    @ConditionalOnMissingBean(OssDefaultClientResolver.class)
    public OssDefaultClientResolver ossDefaultClientResolver(OssProperties ossProperties) {
        return new OssDefaultClientResolver(ossProperties);
    }

    /**
     * 建立文件上传编排组件；无显式操作域时按默认客户端自动建域。
     *
     * @param ossDefaultClientResolver 默认客户端标识解析器
     * @return 文件上传编排组件
     */
    @Bean
    public FileUploadContext fileUploadContext(
            OssDefaultClientResolver ossDefaultClientResolver) {
        return new FileUploadContext(ossDefaultClientResolver);
    }

}
