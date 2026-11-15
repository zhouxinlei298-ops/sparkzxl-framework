package com.github.sparkzxl.core.json;

import com.github.sparkzxl.core.json.impl.gson.GsonImpl;
import com.github.sparkzxl.core.json.impl.jackson.JacksonImpl;
import java.util.Arrays;
import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * description: Json 工具类
 *
 * <p>057 起 fastjson 实现已删除：首选 Jackson（运行时默认），gson 保留为 SPI 备胎。</p>
 *
 * @author zhouxinlei
 * @since 2023-01-01 11:49:09
 */
@Slf4j
public class JsonUtils {

    static String PREFER_JSON_FRAMEWORK_NAME = "spring.json-framework.prefer";

    private static volatile JSON json;

    public static JSON getJson() {
        if (json == null) {
            synchronized (JsonUtils.class) {
                if (json == null) {
                    String preferJsonFrameworkName = System.getProperty(PREFER_JSON_FRAMEWORK_NAME);
                    if (StringUtils.isNotEmpty(preferJsonFrameworkName)) {
                        try {
                            JSON instance = null;
                            switch (preferJsonFrameworkName) {
                                case "jackson":
                                    instance = new JacksonImpl();
                                    break;
                                case "gson":
                                    instance = new GsonImpl();
                                    break;
                                default:
                                    break;
                            }
                            if (instance != null && instance.isSupport()) {
                                json = instance;
                            }
                        } catch (Throwable ignore) {
                            log.error(ignore.getMessage());
                        }
                    }
                    if (json == null) {
                        List<Class<? extends JSON>> jsonClasses = Arrays.asList(
                                JacksonImpl.class,
                                GsonImpl.class);
                        for (Class<? extends JSON> jsonClass : jsonClasses) {
                            try {
                                JSON instance = jsonClass.getConstructor().newInstance();
                                if (instance.isSupport()) {
                                    json = instance;
                                    break;
                                }
                            } catch (Throwable ignore) {

                            }
                        }
                    }
                    if (json == null) {
                        throw new IllegalStateException("unable to find out any json framework (e.g. jackson, gson) from jvm env. " +
                                "Please import at least one json framework.");
                    }
                }
            }
        }
        return json;
    }
}
