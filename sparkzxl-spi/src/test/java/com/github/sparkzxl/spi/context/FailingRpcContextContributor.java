package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class FailingRpcContextContributor extends OrderedRpcContextContributor {
    public FailingRpcContextContributor() {
        super("failing", 0, true, true);
    }
}
