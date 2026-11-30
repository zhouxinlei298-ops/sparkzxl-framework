package com.github.sparkzxl.core.context;

import com.github.sparkzxl.spi.context.ContextSnapshot;
import com.github.sparkzxl.spi.context.ContextPropagation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreContextContributorRegistrationTest {

    @Test
    void defaultContributorsAreLoaded() {
        ContextSnapshot snapshot = ContextPropagation.captureAll();

        assertTrue(snapshot.getParts().containsKey(MdcContextContributor.class.getName()));
        assertTrue(snapshot.getParts().containsKey(OtelContextContributor.class.getName()));
        assertTrue(snapshot.getParts().containsKey(RequestContextContributor.class.getName()));

        assertEquals(0, snapshot.getParts().get(MdcContextContributor.class.getName()).getOrder());
        assertEquals(-100, snapshot.getParts().get(OtelContextContributor.class.getName()).getOrder());
        assertEquals(10, snapshot.getParts().get(RequestContextContributor.class.getName()).getOrder());
    }
}
