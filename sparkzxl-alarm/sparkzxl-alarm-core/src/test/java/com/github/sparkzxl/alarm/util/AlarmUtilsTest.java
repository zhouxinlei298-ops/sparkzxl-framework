package com.github.sparkzxl.alarm.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AlarmUtilsTest {

    @Test
    void onlyShowsPrefixOfLongTokens() {
        assertEquals("abcdef***", AlarmUtils.maskTokenId("abcdef123456"));
        assertEquals("***", AlarmUtils.maskTokenId("abcdef"));
        assertEquals("***", AlarmUtils.maskTokenId("abc"));
        assertEquals("***", AlarmUtils.maskTokenId(""));
        assertEquals("***", AlarmUtils.maskTokenId(null));
    }
}
