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
    void configuredHeadersOverrideDefaultsAndForbiddenHeadersRemainBlocked() {
        Set<String> headers = RpcContextHeaders.resolve("tenantId,areaCode,gray-flag,x-authorization-oauth");

        assertEquals(new LinkedHashSet<>(Arrays.asList("tenantId", "gray-flag")), headers);
        assertTrue(headers.contains("gray-flag"));
        assertFalse(headers.contains("areaCode"));
        assertFalse(headers.contains("x-authorization-oauth"));
    }
}
