package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Join
public abstract class OrderedRpcContextContributor implements RpcContextContributor {

    static final List<String> EVENTS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final String name;
    private final int order;
    private final boolean failSerialize;
    private final boolean failDeserialize;

    protected OrderedRpcContextContributor(String name, int order) {
        this(name, order, false, false);
    }

    protected OrderedRpcContextContributor(String name, int order, boolean failSerialize, boolean failDeserialize) {
        this.name = name;
        this.order = order;
        this.failSerialize = failSerialize;
        this.failDeserialize = failDeserialize;
    }

    @Override
    public int order() {
        return order;
    }

    @Override
    public Map<String, String> serialize() {
        if (failSerialize) {
            throw new IllegalStateException("serialize failure");
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put(name, name);
        return values;
    }

    @Override
    public void deserialize(Map<String, String> payload) {
        if (failDeserialize) {
            throw new IllegalStateException("deserialize failure");
        }
        EVENTS.add(name + "=" + payload.get(name));
    }
}
