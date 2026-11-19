package com.github.sparkzxl.oss.operation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.oss.enums.RegisterMode;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.properties.OssProperties;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * 验证默认 OSS 客户端标识解析规则。
 *
 * @author zhouxinlei
 * @since 2026-11-19
 * @see OssDefaultClientResolver
 */
public class OssDefaultClientResolverTest {

    static OssProperties yamlProperties(Configuration... configs) {
        OssProperties properties = new OssProperties();
        properties.setRegister(RegisterMode.YAML);
        properties.setConfigs(Arrays.asList(configs));
        return properties;
    }

    static Configuration config(String clientId) {
        Configuration configuration = new Configuration();
        configuration.setClientId(clientId);
        return configuration;
    }

    @Test
    public void explicitPropertyWinsOverYamlConfigs() {
        OssProperties properties = yamlProperties(config("yaml-client"));
        properties.setDefaultClientId("explicit-client");
        assertEquals("explicit-client", new OssDefaultClientResolver(properties).requireClientId());
    }

    @Test
    public void resolvesSingleYamlClient() {
        OssProperties properties = yamlProperties(config("only-client"));
        assertEquals("only-client", new OssDefaultClientResolver(properties).requireClientId());
    }

    @Test
    public void rejectsSingleYamlClientWithoutClientId() {
        try {
            new OssDefaultClientResolver(yamlProperties(config(""))).requireClientId();
            fail("must reject missing client-id");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("client-id"));
        }
    }

    @Test
    public void rejectsMultipleYamlClientsWithoutExplicitProperty() {
        OssProperties properties = yamlProperties(config("client-a"), config("client-b"));
        try {
            new OssDefaultClientResolver(properties).requireClientId();
            fail("must require explicit default client");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("oss.default-client-id"));
        }
    }

    @Test
    public void fallsBackToCurrentTenantWhenNoExplicitClient() {
        RequestLocalContextHolder.setTenantId("tenant-a");
        try {
            OssProperties properties = yamlProperties(config("client-a"), config("client-b"));
            assertEquals("tenant-a", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void rejectsFileRegisterModeWithoutExplicitProperty() {
        OssProperties properties = new OssProperties();
        properties.setRegister(RegisterMode.FILE);
        properties.setConfigs(Collections.emptyList());
        try {
            new OssDefaultClientResolver(properties).requireClientId();
            fail("must require explicit default client");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("oss.default-client-id"));
        }
    }

    @Test
    public void rejectsMissingYamlConfigs() {
        OssProperties properties = new OssProperties();
        properties.setRegister(RegisterMode.YAML);
        try {
            new OssDefaultClientResolver(properties).requireClientId();
            fail("must require explicit default client");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("oss.default-client-id"));
        }
    }
}
