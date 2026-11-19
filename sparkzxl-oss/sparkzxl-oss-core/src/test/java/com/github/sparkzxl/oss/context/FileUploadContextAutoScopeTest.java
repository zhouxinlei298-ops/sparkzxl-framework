package com.github.sparkzxl.oss.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.enums.RegisterMode;
import com.github.sparkzxl.oss.executor.OssExecutor;
import com.github.sparkzxl.oss.listener.OssOperationScopeUploadListenerTest.StubFactoryContext;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import com.github.sparkzxl.oss.operation.OssOperationContextManager;
import com.github.sparkzxl.oss.operation.OssOperationContextScope;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.properties.OssProperties;
import org.junit.Test;

import java.lang.reflect.Field;

/**
 * 验证文件上传编排组件的自动建域兜底：无域自动建、用后关，有域复用不关外层。
 *
 * @author zhouxinlei
 * @since 2026-11-19
 * @see FileUploadContext
 */
public class FileUploadContextAutoScopeTest {

    private FileUploadContext context(OssProperties properties, StubFactoryContext factory)
            throws Exception {
        OssTemplate ossTemplate = new OssTemplate();
        ossTemplate.setOssProperties(properties);
        ossTemplate.setOssExecutorFactoryContext(factory);
        FileUploadContext context = new FileUploadContext(new OssDefaultClientResolver(properties));
        Field templateField = FileUploadContext.class.getDeclaredField("ossTemplate");
        templateField.setAccessible(true);
        templateField.set(context, ossTemplate);
        return context;
    }

    private static OssProperties yamlProperties(String clientId) {
        OssProperties properties = new OssProperties();
        properties.setRegister(RegisterMode.YAML);
        Configuration configuration = new Configuration();
        configuration.setClientId(clientId);
        configuration.setClientType("minio");
        configuration.setEndpoint("https://storage.example");
        configuration.setBucketName("bucket");
        configuration.setAccessKey("test-access");
        configuration.setSecretKey("test-secret");
        properties.setConfigs(java.util.Collections.singletonList(configuration));
        return properties;
    }

    @Test
    public void buildsTemporaryScopeWhenAbsent() throws Exception {
        OssProperties properties = yamlProperties("fixed-client");
        StubFactoryContext factory = new StubFactoryContext(properties.getConfigs().get(0));
        FileUploadContext context = context(properties, factory);
        // 临时域仅覆盖本次调用求值，返回纯值后域关闭。
        assertEquals("fixed-client:bucket", context.getObjectUrl("bucket", "object"));
        assertThrows(IllegalStateException.class, OssOperationContextManager::requiredHandle);
        assertEquals(1, factory.builds.get());
    }

    @Test
    public void reusesOuterScopeAndLeavesItOpen() throws Exception {
        OssProperties properties = yamlProperties("fixed-client");
        StubFactoryContext factory = new StubFactoryContext(properties.getConfigs().get(0));
        OssTemplate ossTemplate = new OssTemplate();
        ossTemplate.setOssProperties(properties);
        ossTemplate.setOssExecutorFactoryContext(factory);
        FileUploadContext context = context(properties, factory);
        try (OssOperationContextScope outer = ossTemplate.openOperation("fixed-client")) {
            OssExecutor executor = context.obtainExecutor();
            assertEquals("bucket", executor.obtainConfigInfo().getBucketName());
            // 编排组件复用外层域，方法结束不得关闭它。
            assertNotNull(OssOperationContextManager.requiredHandle());
        }
        assertThrows(IllegalStateException.class, OssOperationContextManager::requiredHandle);
        assertEquals(1, factory.builds.get());
    }
}
