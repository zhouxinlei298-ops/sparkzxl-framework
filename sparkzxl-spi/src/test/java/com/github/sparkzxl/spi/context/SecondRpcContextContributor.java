package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class SecondRpcContextContributor extends OrderedRpcContextContributor {
    public SecondRpcContextContributor() {
        super("second", 2);
    }
}
