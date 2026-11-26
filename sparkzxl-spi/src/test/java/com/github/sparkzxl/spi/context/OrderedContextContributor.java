package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

import java.util.Collections;
import java.util.List;

@Join
public abstract class OrderedContextContributor implements ContextContributor {

    static final List<String> EVENTS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final String name;
    private final int order;

    protected OrderedContextContributor(String name, int order) {
        this.name = name;
        this.order = order;
    }

    @Override
    public int order() {
        return order;
    }

    @Override
    public ContextSnapshot.Part capture() {
        return ContextSnapshot.Part.of(getClass().getName(), order, name);
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        EVENTS.add("restore:" + name);
        return new ContextScope(Collections.singletonList(() -> EVENTS.add("cleanup:" + name)));
    }
}
