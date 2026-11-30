package com.github.sparkzxl.spi.context;

import com.github.sparkzxl.spi.Join;

@Join
public class FailingCaptureContextContributor implements ContextContributor {

    @Override
    public int order() {
        return -1;
    }

    @Override
    public ContextSnapshot.Part capture() {
        throw new IllegalStateException("capture failure");
    }

    @Override
    public ContextScope restore(ContextSnapshot.Part part) {
        return ContextScope.empty();
    }
}
