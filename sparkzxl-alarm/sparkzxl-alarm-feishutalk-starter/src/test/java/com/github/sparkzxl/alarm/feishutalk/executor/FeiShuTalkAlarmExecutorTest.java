package com.github.sparkzxl.alarm.feishutalk.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.sparkzxl.alarm.entity.AlarmResponse;
import com.github.sparkzxl.alarm.enums.AlarmErrorEnum;
import com.github.sparkzxl.alarm.exception.AsyncCallException;
import com.github.sparkzxl.alarm.feishutalk.entity.FeiShuTalkMessage;
import com.github.sparkzxl.alarm.feishutalk.sign.FeiShuTalkAlarmSignAlgorithm;
import com.github.sparkzxl.alarm.properties.AlarmProperties;
import com.github.sparkzxl.alarm.send.AlarmCallback;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeiShuTalkAlarmExecutorTest {

    private final ThreadPoolExecutor pool = (ThreadPoolExecutor) Executors.newFixedThreadPool(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final CompletableFuture<String> success = new CompletableFuture<>();
    private final CompletableFuture<AlarmCallback<?>> failure = new CompletableFuture<>();
    private final AlarmProperties.AlarmConfig config = new AlarmProperties.AlarmConfig();
    private final FeiShuTalkMessage message = new FeiShuTalkMessage();
    private HttpServer server;

    private class Executor extends FeiShuTalkAlarmExecutor {
        Executor() {
            super(new FeiShuTalkAlarmSignAlgorithm());
            alarmProperties = new AlarmProperties();
            alarmThreadPoolExecutor = pool;
            alarmAsyncCallback = (id, body) -> success.complete(id + "/" + body);
            alarmExceptionCallback = failure::complete;
        }

        AlarmResponse submit(int readTimeout) {
            alarmProperties.setHttpReadTimeoutMs(readTimeout);
            return sendAlarm("id", config, message);
        }
    }

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                release.await(10, TimeUnit.SECONDS);
                byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        config.setRobotUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        config.setTokenId("test");
        config.setAsync(true);
    }

    @AfterEach
    void stopServer() {
        release.countDown();
        server.stop(0);
        pool.shutdownNow();
    }

    @Test
    void acceptsBeforeResponseAndReportsBodyThroughCallback() throws Exception {
        Executor executor = new Executor();
        AlarmResponse accepted = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> executor.submit(5000));
        assertEquals(AlarmErrorEnum.SUCCESS.getErrorCode(), accepted.getCode());
        assertEquals("id", accepted.getData());
        assertNull(success.getNow(null));
        release.countDown();
        assertEquals("id/ok", success.get(3, TimeUnit.SECONDS));
        assertNull(failure.getNow(null));
    }

    @Test
    void readTimeoutOnlyTriggersFailureCallback() throws Exception {
        AlarmResponse accepted = new Executor().submit(200);
        assertEquals(AlarmErrorEnum.SUCCESS.getErrorCode(), accepted.getCode());
        AlarmCallback<?> callback = failure.get(3, TimeUnit.SECONDS);
        assertEquals("id", callback.getAlarmId());
        assertSame(message, callback.getMessage());
        assertTrue(callback.getException() instanceof AsyncCallException);
        assertNull(success.getNow(null));
    }
}
