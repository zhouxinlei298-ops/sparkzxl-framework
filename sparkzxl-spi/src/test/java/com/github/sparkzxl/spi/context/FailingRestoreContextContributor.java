package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class FailingRestoreContextContributor implements ContextContributor {

    @Override
    public int order() {
        return 1;
    }

    @Override
    public ContextSnapshot.Part capture() {
        return ContextSnapshot.Part.of("failingRestore", order(), true);
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        throw new IllegalStateException("restore failure");
    }
}
