package com.github.sparkzxl.spi.context;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContextPropagationTest {

    @Test
    void restoresAscendingAndCleansDescending() {
        OrderedContextContributor.EVENTS.clear();
        ContextSnapshot snapshot = ContextPropagation.captureAll();

        try (ContextScope ignored = ContextPropagation.open(snapshot)) {
            assertTrue(OrderedContextContributor.EVENTS.contains("restore:first"));
            assertTrue(OrderedContextContributor.EVENTS.contains("restore:second"));
        }

        assertEquals("restore:first,restore:second,cleanup:second,cleanup:first",
                String.join(",", OrderedContextContributor.EVENTS));
    }

    @Test
    void captureFailureIsIsolated() {
        ContextSnapshot snapshot = ContextPropagation.captureAll();
        assertEquals(FirstContextContributor.class.getName(),
                snapshot.getParts().get(FirstContextContributor.class.getName())
                .getName());
        assertEquals(SecondContextContributor.class.getName(),
                snapshot.getParts().get(SecondContextContributor.class.getName())
                .getName());
    }

    @Test
    void restoreFailureIsIsolated() {
        ContextSnapshot snapshot = ContextPropagation.captureAll();
        try (ContextScope ignored = ContextPropagation.open(snapshot)) {
            assertTrue(OrderedContextContributor.EVENTS.contains("restore:first"));
            assertTrue(OrderedContextContributor.EVENTS.contains("restore:second"));
        }
    }

    @Test
    void snapshotPartsAreImmutable() {
        ContextSnapshot snapshot = ContextPropagation.captureAll();
        Map<String, ContextSnapshot.Part> parts = snapshot.getParts();
        assertThrows(UnsupportedOperationException.class,
                () -> parts.put("new", ContextSnapshot.Part.empty()));
    }
}
