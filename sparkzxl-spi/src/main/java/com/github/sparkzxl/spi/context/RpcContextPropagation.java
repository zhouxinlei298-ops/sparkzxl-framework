package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.ExtensionLoader;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RPC 上下文统一传播器。
 *
 * @author zhouxinlei
 * @since 2026-11-26
 */
@Slf4j
public final class RpcContextPropagation {

    private static final List<RpcContextContributor> CONTRIBUTORS = loadContributors();

    private RpcContextPropagation() {
    }

    public static Map<String, String> serializeAll() {
        Map<String, String> payload = new LinkedHashMap<>();
        for (RpcContextContributor contributor : CONTRIBUTORS) {
            try {
                Map<String, String> values = contributor.serialize();
                if (values != null) {
                    payload.putAll(values);
                }
            } catch (Exception e) {
                log.warn("Serialize rpc context failed, contributor={}", contributor.getClass().getName(), e);
            }
        }
        return Collections.unmodifiableMap(payload);
    }

    public static void deserialize(Map<String, String> payload) {
        Map<String, String> values = payload == null ? Collections.emptyMap() : payload;
        for (RpcContextContributor contributor : CONTRIBUTORS) {
            try {
                contributor.deserialize(values);
            } catch (Exception e) {
                log.warn("Deserialize rpc context failed, contributor={}", contributor.getClass().getName(), e);
            }
        }
    }

    private static List<RpcContextContributor> loadContributors() {
        List<RpcContextContributor> contributors = new ArrayList<>(
                ExtensionLoader.getExtensionLoader(RpcContextContributor.class).getJoins());
        contributors.sort(Comparator.comparingInt(RpcContextContributor::order));
        contributors.forEach(contributor -> log.info(
                "Registered RpcContextContributor, class={}, order={}",
                contributor.getClass().getName(), contributor.order()));
        return contributors;
    }
}
