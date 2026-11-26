package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class FirstRpcContextContributor extends OrderedRpcContextContributor {
    public FirstRpcContextContributor() {
        super("first", 1);
    }
}
