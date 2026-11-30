package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class FirstContextContributor extends OrderedContextContributor {
    public FirstContextContributor() {
        super("first", 1);
    }
}
