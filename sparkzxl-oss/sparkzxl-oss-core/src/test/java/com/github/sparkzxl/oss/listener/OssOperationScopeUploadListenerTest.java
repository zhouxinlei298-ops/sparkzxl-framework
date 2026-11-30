package com.github.sparkzxl.oss.listener;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.enums.RegisterMode;
import com.github.sparkzxl.oss.executor.OssExecutor;
import com.github.sparkzxl.oss.executor.OssExecutorFactoryContext;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import com.github.sparkzxl.oss.operation.OssOperationContextManager;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.properties.OssProperties;
import com.github.sparkzxl.oss.provider.OssConfigProvider;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证显式操作域上传监听器的真实建域、复用与关闭行为。
 *
 * @author zhouxinlei
 * @since 2026-11-19
 * @see OssOperationScopeUploadListener
 */
public class OssOperationScopeUploadListenerTest {

    /** 监听器不消费 invocation，统一传 null 占位。 */
    private static final MethodInvocation INVOCATION = null;

    private OssOperationScopeUploadListener listener;

    @After
    public void drainLeftoverScope() {
        // 建域失败场景不产生残留；此处仅为防御跨测试泄漏。
        if (listener != null) {
            listener.afterListener(INVOCATION);
        }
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
        properties.setConfigs(Collections.singletonList(configuration));
        return properties;
    }

    private OssOperationScopeUploadListener listener(
            StubFactoryContext factory, OssProperties properties) {
        OssTemplate ossTemplate = new OssTemplate();
        ossTemplate.setOssProperties(properties);
        ossTemplate.setOssExecutorFactoryContext(factory);
        this.listener = new OssOperationScopeUploadListener(
                ossTemplate, new OssDefaultClientResolver(properties));
        return this.listener;
    }

    @Test
    public void opensAndClosesScopeAroundInvocation() {
        OssProperties properties = yamlProperties("fixed-client");
        StubFactoryContext factory = new StubFactoryContext(properties.getConfigs().get(0));
        OssOperationScopeUploadListener listener = listener(factory, properties);
        listener.onListener(INVOCATION);
        assertEquals(
                "fixed-client",
                OssOperationContextManager.requiredHandle().getContext().getClientId());
        listener.afterListener(INVOCATION);
        assertThrows(IllegalStateException.class, OssOperationContextManager::requiredHandle);
        assertEquals(1, factory.builds.get());
    }

    @Test
    public void reusesNestedScopeForSameClient() {
        OssProperties properties = yamlProperties("fixed-client");
        StubFactoryContext factory = new StubFactoryContext(properties.getConfigs().get(0));
        OssOperationScopeUploadListener listener = listener(factory, properties);
        listener.onListener(INVOCATION);
        listener.onListener(INVOCATION);
        assertEquals(
                "fixed-client",
                OssOperationContextManager.requiredHandle().getContext().getClientId());
        listener.afterListener(INVOCATION);
        listener.afterListener(INVOCATION);
        assertThrows(IllegalStateException.class, OssOperationContextManager::requiredHandle);
        assertEquals(1, factory.builds.get());
    }

    @Test
    public void afterListenerWithoutOnListenerIsSafe() {
        OssProperties properties = yamlProperties("fixed-client");
        StubFactoryContext factory = new StubFactoryContext(properties.getConfigs().get(0));
        OssOperationScopeUploadListener fresh = listener(factory, properties);
        fresh.afterListener(INVOCATION);
        assertThrows(IllegalStateException.class, OssOperationContextManager::requiredHandle);
        assertEquals(0, factory.builds.get());
    }

    @Test
    public void unresolvedClientIdPropagatesAndLeavesNoScope() {
        StubFactoryContext factory = new StubFactoryContext();
        OssOperationScopeUploadListener broken = listener(factory, new OssProperties());
        assertThrows(IllegalStateException.class, () -> broken.onListener(INVOCATION));
        broken.afterListener(INVOCATION);
        assertEquals(0, factory.builds.get());
    }

    @Test
    public void failedOpenPropagatesAndLeavesNoScope() {
        // 解析出的目标未登记进工厂，open 必须拒绝并传播。
        StubFactoryContext factory = new StubFactoryContext();
        OssOperationScopeUploadListener broken = listener(factory, yamlProperties("unknown-client"));
        try {
            broken.onListener(INVOCATION);
            fail("must propagate open failure");
        } catch (IllegalStateException e) {
            // open 对未登记目标拒绝访问，异常按预期传播。
        }
        broken.afterListener(INVOCATION);
        assertEquals(0, factory.builds.get());
    }

    /** 覆写客户端构建的测试工厂，计数构建次数并返回代理执行器。 */
    public static class StubFactoryContext extends OssExecutorFactoryContext {

        public final AtomicInteger builds = new AtomicInteger();

        public StubFactoryContext(Configuration... registered) {
            super(new StubProvider(registered), null);
        }

        @Override
        protected OssExecutor buildExecutor(Configuration c) {
            builds.incrementAndGet();
            return (OssExecutor)
                    Proxy.newProxyInstance(
                            OssExecutor.class.getClassLoader(),
                            new Class<?>[] {OssExecutor.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("showdown")) {
                                    return null;
                                }
                                if (method.getName().equals("obtainConfigInfo")) {
                                    return c;
                                }
                                if (method.getName().equals("getObjectUrl")) {
                                    return c.getClientId() + ":" + args[0];
                                }
                                return null;
                            });
        }
    }

    /** 按 clientId 返回登记配置的测试提供器。 */
    public static class StubProvider implements OssConfigProvider {

        final Map<String, Configuration> data = new HashMap<>();

        StubProvider(Configuration... registered) {
            for (Configuration configuration : registered) {
                data.put(configuration.getClientId(), configuration);
            }
        }

        @Override
        public Configuration load(String clientId) {
            return data.get(clientId);
        }

        @Override
        public List<Configuration> loadConfigurationList() {
            return new ArrayList<>(data.values());
        }
    }
}
