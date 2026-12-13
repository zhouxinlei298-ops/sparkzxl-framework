package com.github.sparkzxl.alarm.util;

public final class AlarmUtils {

    private AlarmUtils() {
    }

    public static String maskTokenId(String tokenId) {
        return tokenId == null || tokenId.length() <= 6 ? "***" : tokenId.substring(0, 6) + "***";
    }
}
