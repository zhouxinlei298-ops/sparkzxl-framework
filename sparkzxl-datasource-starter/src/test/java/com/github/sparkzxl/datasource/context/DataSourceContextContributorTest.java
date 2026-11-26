package com.github.sparkzxl.datasource.context;

import com.baomidou.dynamic.datasource.toolkit.DynamicDataSourceContextHolder;
import com.github.sparkzxl.spi.context.ContextPropagation;
import com.github.sparkzxl.spi.context.ContextScope;
import com.github.sparkzxl.spi.context.ContextSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataSourceContextContributorTest {

    @AfterEach
    void cleanup() {
        DynamicDataSourceContextHolder.clear();
    }

    @Test
    void contributorIsRegisteredBySpi() {
        DynamicDataSourceContextHolder.push("primary");
        ContextSnapshot snapshot = ContextPropagation.captureAll();
        ContextSnapshot.Part part = snapshot.getParts().get(DataSourceContextContributor.class.getName());

        assertNotNull(part);
        assertEquals(100, part.getOrder());
        assertEquals("primary", part.getValue());
    }

    @Test
    void restoresAndClearsDataSourceKey() {
        DataSourceContextContributor contributor = new DataSourceContextContributor();
        DynamicDataSourceContextHolder.push("primary");
        ContextSnapshot.Part part = contributor.capture();

        try (ContextScope ignored = contributor.restore(part)) {
            assertEquals("primary", DynamicDataSourceContextHolder.peek());
        }

        assertNull(DynamicDataSourceContextHolder.peek());
        assertTrue(ContextPropagation.captureAll().getParts()
                .containsKey(DataSourceContextContributor.class.getName()));
    }
}
