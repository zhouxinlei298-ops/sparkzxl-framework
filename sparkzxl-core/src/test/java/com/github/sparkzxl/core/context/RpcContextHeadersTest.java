package com.github.sparkzxl.core.context;

import java.util.Collections;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RpcContextHeadersTest {

    @Test
    void defaultsContainBusinessHeadersOnly() {
        assertTrue(RpcContextHeaders.defaults().contains("tenantId"));
        assertFalse(RpcContextHeaders.defaults().contains("traceId"));
        assertFalse(RpcContextHeaders.defaults().contains("areaCode"));
        assertFalse(RpcContextHeaders.defaults().contains("x-authorization-oauth"));
    }

    @Test
    void configuredHeadersExtendDefaultsAndForbiddenHeadersRemainBlocked() {
        Set<String> headers = RpcContextHeaders.resolve("areaCode,gray-flag,x-authorization-oauth");

        // 配置仅增量追加：默认集保持，禁止键被过滤
        assertTrue(headers.containsAll(RpcContextHeaders.defaults()));
        assertTrue(headers.contains("gray-flag"));
        assertEquals(RpcContextHeaders.defaults().size() + 1, headers.size());
        assertFalse(headers.contains("areaCode"));
        assertFalse(headers.contains("x-authorization-oauth"));
    }
}
