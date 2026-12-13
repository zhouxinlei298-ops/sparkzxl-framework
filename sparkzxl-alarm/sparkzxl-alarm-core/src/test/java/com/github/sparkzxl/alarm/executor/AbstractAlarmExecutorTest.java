package com.github.sparkzxl.alarm.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.sparkzxl.alarm.entity.AlarmResponse;
import com.github.sparkzxl.alarm.entity.MsgType;
import com.github.sparkzxl.alarm.enums.AlarmChannel;
import com.github.sparkzxl.alarm.enums.AlarmErrorEnum;
import com.github.sparkzxl.alarm.exception.AlarmException;
import com.github.sparkzxl.alarm.properties.AlarmProperties;
import com.github.sparkzxl.alarm.properties.AlarmProperties.AlarmChannelConfig;
import com.github.sparkzxl.alarm.properties.AlarmProperties.AlarmConfig;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class AbstractAlarmExecutorTest {

    private final AbstractAlarmExecutor executor = new AbstractAlarmExecutor() {
        @Override
        protected <T extends MsgType> AlarmResponse sendAlarm(String id, AlarmConfig config, T message) {
            throw new AssertionError();
        }

        @Override
        public String named() {
            return "test";
        }
    };

    @Test
    void distinguishesDisabledMissingAndConfiguredChannels() {
        executor.alarmProperties = new AlarmProperties();
        AlarmException disabled = assertThrows(AlarmException.class, this::selectRobot);
        assertEquals(AlarmErrorEnum.ALARM_DISABLED.getErrorCode(), disabled.getErrorCode());

        executor.alarmProperties.setEnabled(true);
        AlarmException missing = assertThrows(AlarmException.class, this::selectRobot);
        assertEquals("D206", missing.getErrorCode());
        assertEquals("未配置告警渠道[wetalk]", missing.getErrorMsg());

        AlarmChannelConfig channel = new AlarmChannelConfig();
        AlarmConfig robot = new AlarmConfig();
        channel.setConfigs(Collections.singletonList(robot));
        executor.alarmProperties.getChannel().put(AlarmChannel.WETALK, channel);
        assertSame(robot, selectRobot());
    }

    private AlarmConfig selectRobot() {
        return executor.getAlarmConfig(AlarmChannel.WETALK, robots -> robots.get(0));
    }
}
