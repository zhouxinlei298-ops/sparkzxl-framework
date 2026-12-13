package com.github.sparkzxl.alarm.aop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.sparkzxl.alarm.annotation.Alarm;
import com.github.sparkzxl.alarm.entity.AlarmRequest;
import com.github.sparkzxl.alarm.entity.AlarmTemplate;
import com.github.sparkzxl.alarm.send.AlarmClient;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

class AlarmAnnotationInterceptorTest {

    private final List<AlarmRequest> sent = new ArrayList<>();

    @Test
    void propagatesTheOriginalExceptionEvenIfSendingFails() {
        for (boolean failSend : new boolean[]{false, true}) {
            Service service = proxy(failSend);
            IllegalArgumentException failure = new IllegalArgumentException("business");
            assertSame(failure, assertThrows(IllegalArgumentException.class, () -> service.fail(failure)));
        }
        assertEquals(2, sent.size());
        sent.forEach(request -> assertEquals("❌", request.getVariables().get("state")));
    }

    @Test
    void missingHandlerAndFailedRobotSendPreserveSuccessfulResult() {
        Object result = new Object();
        assertSame(result, proxy(true).succeed(result));
        assertEquals(1, sent.size());
        assertEquals("✅", sent.get(0).getVariables().get("state"));
    }

    private Service proxy(boolean failSend) {
        AlarmClient client = (AlarmClient) Proxy.newProxyInstance(AlarmClient.class.getClassLoader(),
                new Class<?>[]{AlarmClient.class}, (proxy, method, args) -> {
                    sent.add((AlarmRequest) args[args.length - 1]);
                    if (failSend) {
                        throw new IllegalStateException("send");
                    }
                    return null;
                });
        AlarmTemplate template = new AlarmTemplate();
        template.setTemplateContent("test");
        ProxyFactory factory = new ProxyFactory(new Service());
        factory.addAdvice(new AlarmAnnotationInterceptor(id -> template, client));
        return (Service) factory.getProxy();
    }

    public static class Service {
        @Alarm(templateId = "test")
        public void fail(IllegalArgumentException failure) {
            throw failure;
        }

        @Alarm(templateId = "test", robotId = "robot", variablesBeanName = "missing")
        public Object succeed(Object value) {
            return value;
        }
    }
}
