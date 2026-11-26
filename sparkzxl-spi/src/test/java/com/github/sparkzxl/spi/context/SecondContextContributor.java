package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class SecondContextContributor extends OrderedContextContributor {
    public SecondContextContributor() {
        super("second", 2);
    }
}
