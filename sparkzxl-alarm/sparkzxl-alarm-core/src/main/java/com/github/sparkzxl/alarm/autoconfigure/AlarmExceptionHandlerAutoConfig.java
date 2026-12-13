package com.github.sparkzxl.alarm.autoconfigure;

import com.github.sparkzxl.alarm.support.AlarmExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * description: 告警异常处理器自动装配，跟随 alarm 装配开关注册，可通过
 * spring.alarm.exception-handler.enabled=false 显式关闭
 *
 * @author zhouxinlei
 */
@Configuration
@AutoConfigureAfter(AlarmAutoConfig.class)
@ConditionalOnBean(AlarmAutoConfig.class)
@ConditionalOnProperty(prefix = "spring.alarm.exception-handler", name = "enabled",
        havingValue = "true", matchIfMissing = true)
@Import(AlarmExceptionHandler.class)
public class AlarmExceptionHandlerAutoConfig {
}
