package com.github.sparkzxl.alarm.loadbalancer;

import static org.junit.jupiter.api.Assertions.assertSame;

import com.github.sparkzxl.alarm.properties.AlarmProperties.AlarmConfig;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RoundRobinAlarmLoadBalancerTest {

    @Test
    void rotatesThroughAllRobotsAndHandlesOverflow() throws Exception {
        RoundRobinAlarmLoadBalancer balancer = new RoundRobinAlarmLoadBalancer();
        List<AlarmConfig> robots = Arrays.asList(new AlarmConfig(), new AlarmConfig(), new AlarmConfig());
        for (int i = 0; i < 9; i++) {
            assertSame(robots.get(i % 3), balancer.choose(robots));
        }

        Field index = RoundRobinAlarmLoadBalancer.class.getDeclaredField("index");
        index.setAccessible(true);
        ((AtomicInteger) index.get(balancer)).set(Integer.MAX_VALUE);
        assertSame(robots.get(1), balancer.choose(robots));
        assertSame(robots.get(1), balancer.chooseDesignatedRobot("default", robots));
        assertSame(robots.get(2), balancer.choose(robots));
    }
}
