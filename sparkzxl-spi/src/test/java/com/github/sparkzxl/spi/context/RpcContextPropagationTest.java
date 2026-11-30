package com.github.sparkzxl.spi.context;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RpcContextPropagationTest {

    @Test
    void serializesAndDeserializesByOrder() {
        OrderedRpcContextContributor.EVENTS.clear();
        Map<String, String> payload = RpcContextPropagation.serializeAll();
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("first", "first");
        expected.put("second", "second");
        assertEquals(expected, payload);
        RpcContextPropagation.deserialize(payload);
        assertEquals("first=first,second=second",
                String.join(",", OrderedRpcContextContributor.EVENTS));
    }

    @Test
    void rpcFailuresAreIsolated() {
        Map<String, String> payload = RpcContextPropagation.serializeAll();
        OrderedRpcContextContributor.EVENTS.clear();
        RpcContextPropagation.deserialize(Collections.emptyMap());
        assertEquals("first=null,second=null",
                String.join(",", OrderedRpcContextContributor.EVENTS));
        Map<String, String> merged = new LinkedHashMap<>();
        merged.put("first", "first");
        merged.put("second", "second");
        assertEquals(merged,
                new LinkedHashMap<>(payload));
    }
}
