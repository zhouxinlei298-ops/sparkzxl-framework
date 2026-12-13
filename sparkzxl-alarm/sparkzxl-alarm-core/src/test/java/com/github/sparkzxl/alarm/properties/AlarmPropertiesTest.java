package com.github.sparkzxl.alarm.properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class AlarmPropertiesTest {

    @Test
    void bindsHttpTimeoutsInMilliseconds() {
        AlarmProperties defaults = new AlarmProperties();
        assertEquals(3000, defaults.getHttpConnectTimeoutMs());
        assertEquals(5000, defaults.getHttpReadTimeoutMs());

        MapConfigurationPropertySource source = new MapConfigurationPropertySource();
        source.put("spring.alarm.http-connect-timeout-ms", "1250");
        source.put("spring.alarm.http-read-timeout-ms", "2250");
        AlarmProperties bound = new Binder(source).bind("spring.alarm", AlarmProperties.class).get();
        assertEquals(1250, bound.getHttpConnectTimeoutMs());
        assertEquals(2250, bound.getHttpReadTimeoutMs());
    }
}
