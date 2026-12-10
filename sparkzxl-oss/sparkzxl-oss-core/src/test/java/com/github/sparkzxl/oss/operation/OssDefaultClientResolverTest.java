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
    public void resolvesSingleYamlClientForAnyTenant() {
        RequestLocalContextHolder.setTenantId("tenant-x");
        try {
            OssProperties properties = yamlProperties(config("shared-client"));
            assertEquals("shared-client", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void prefersTenantMatchedClientWhenMultiple() {
        RequestLocalContextHolder.setTenantId("client-b");
        try {
            OssProperties properties = yamlProperties(config("client-a"), config("client-b"));
            assertEquals("client-b", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void tenantMatchWinsOverExplicitDefault() {
        RequestLocalContextHolder.setTenantId("client-b");
        try {
            OssProperties properties = yamlProperties(config("client-a"), config("client-b"));
            properties.setDefaultClientId("explicit-client");
            assertEquals("client-b", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void fallsBackToFirstYamlClientWhenTenantDoesNotMatch() {
        RequestLocalContextHolder.setTenantId("tenant-x");
        try {
            OssProperties properties = yamlProperties(config("client-a"), config("client-b"));
            assertEquals("client-a", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void resolvesFirstYamlClientWhenMultipleWithoutTenant() {
        OssProperties properties = yamlProperties(config("client-a"), config("client-b"));
        assertEquals("client-a", new OssDefaultClientResolver(properties).requireClientId());
    }

    @Test
    public void fallsBackToTenantWhenFirstClientIdBlank() {
        RequestLocalContextHolder.setTenantId("tenant-a");
        try {
            OssProperties properties = yamlProperties(config(""));
            assertEquals("tenant-a", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void fallsBackToCurrentTenantWhenConfigsEmpty() {
        RequestLocalContextHolder.setTenantId("tenant-a");
        try {
            OssProperties properties = yamlProperties();
            assertEquals("tenant-a", new OssDefaultClientResolver(properties).requireClientId());
        } finally {
            RequestLocalContextHolder.remove();
        }
    }

    @Test
    public void rejectsFileRegisterModeWithoutExplicitPropertyAndTenant() {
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
    public void rejectsMissingYamlConfigsAndTenant() {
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
