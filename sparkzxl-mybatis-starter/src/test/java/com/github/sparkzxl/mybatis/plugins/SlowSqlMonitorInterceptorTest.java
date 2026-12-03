package com.github.sparkzxl.mybatis.plugins;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.mapping.SqlSource;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.session.ResultHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import com.github.sparkzxl.mybatis.send.SendNoticeService;
import com.github.sparkzxl.mybatis.send.SqlMonitorMessage;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * SlowSqlMonitorInterceptor 主链路安全性回归
 * 覆盖：正常 SQL 零通知透传、慢 SQL 业务栈帧、异常完整 cause 链、字段名脱敏、
 * 线程池饱和主线程不阻塞、停机窗口查询正常返回
 */
class SlowSqlMonitorInterceptorTest {

    private final List<ExecutorService> managedPools = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (ExecutorService pool : managedPools) {
            pool.shutdownNow();
        }
        managedPools.clear();
    }

    // ==================== 用例 ====================

    @Test
    void normalSqlPassesThroughWithoutNotification() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        SlowSqlMonitorInterceptor interceptor = interceptor(5000, defaultPool(), notice);

        Invocation inv = queryInvocation(ms("SELECT 1 FROM dual"), null, 0, null);
        long t0 = System.nanoTime();
        Object result = interceptor.intercept(inv);
        long costMs = (System.nanoTime() - t0) / 1_000_000L;

        // 结果透传、主链路无感知
        assertNotNull(result);
        assertTrue(costMs < 200, "normal sql should not be delayed, cost=" + costMs + "ms");
        // 留出异步窗口确认无投递
        Thread.sleep(200);
        assertTrue(notice.received.isEmpty(), "normal sql must not trigger notification");
    }

    @Test
    void slowSqlMessageContainsBusinessFrames() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        SlowSqlMonitorInterceptor interceptor = interceptor(5, defaultPool(), notice);

        Invocation inv = queryInvocation(ms("SELECT 1 FROM dual"), null, 40, null);
        Object result = interceptor.intercept(inv);
        assertNotNull(result);
        SqlMonitorMessage msg = awaitOne(notice.received, 3000);
        assertEquals(SlowSqlMonitorInterceptor.Type.SLOW_SQL, msg.getType());
        assertTrue(msg.getExecuteTime() >= 5, "executeTime should be >= threshold, got " + msg.getExecuteTime());
        // 业务栈帧：应包含测试类（调用方），而不是空串/框架帧
        assertNotNull(msg.getStackTrace());
        assertTrue(msg.getStackTrace().contains("SlowSqlMonitorInterceptorTest"),
                "slow-sql stack trace must contain business caller frame, got: " + msg.getStackTrace());
    }

    @Test
    void exceptionMessageContainsFullCauseChainAndRethrows() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        SlowSqlMonitorInterceptor interceptor = interceptor(5000, defaultPool(), notice);

        RuntimeException business = new RuntimeException("outer failure",
                new RuntimeException("root cause detail", new SQLException("SQL grammar error")));
        Invocation inv = queryInvocation(ms("SELECT 1 FROM dual"), null, 0, business);

        // 异常必须原样向上抛出（不被监控层吞掉）
        RuntimeException rethrown = assertThrows(RuntimeException.class, () -> interceptor.intercept(inv));
        assertEquals(business, rethrown);

        SqlMonitorMessage msg = awaitOne(notice.received, 3000);
        assertEquals(SlowSqlMonitorInterceptor.Type.SQL_EXCEPTION, msg.getType());
        // 完整 cause 链：顶层语义 + 逐层 Caused by
        assertTrue(msg.getExceptionMsg().contains("outer failure"), msg.getExceptionMsg());
        assertTrue(msg.getExceptionMsg().contains("Caused by: "), msg.getExceptionMsg());
        assertTrue(msg.getExceptionMsg().contains("root cause detail"), msg.getExceptionMsg());
        assertTrue(msg.getExceptionMsg().contains("SQLException"), msg.getExceptionMsg());
        // 堆栈不再跳帧：应包含抛出点附近帧（SQL 异常的栈顶）
        assertFalse(msg.getStackTrace().contains("No relevant stack trace found"));
    }

    @Test
    void sensitiveParameterIsRedactedByName() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        SlowSqlMonitorInterceptor interceptor = interceptor(5000, defaultPool(), notice);

        MappedStatement statement = ms("SELECT * FROM t_user WHERE mobile = ? AND user_name = ?", "mobile", "userName");
        Map<String, Object> param = new HashMap<>();
        param.put("mobile", "13812345678");
        param.put("userName", "zhangsan");
        Invocation inv = queryInvocation(statement, param, 0, new RuntimeException("boom"));

        assertThrows(RuntimeException.class, () -> interceptor.intercept(inv));

        SqlMonitorMessage msg = awaitOne(notice.received, 3000);
        assertTrue(msg.getSql().contains("[REDACTED]"), "sensitive param must be redacted: " + msg.getSql());
        assertTrue(msg.getSql().contains("'zhangsan'"), "normal param must be inlined: " + msg.getSql());
        assertFalse(msg.getSql().contains("13812345678"), "sensitive value must not appear: " + msg.getSql());
    }

    /**
     * MP wrapper 场景：参数对象为 ParamMap{ew=QueryWrapper}，BoundSql 的 propertyName 为
     * "ew.paramNameValuePairs.MPGENVALx" 合成名（不含真实字段名）——
     * 1) 嵌套取值必须成功（值内联进告警 SQL）
     * 2) 脱敏兜底：合成名不携带字段信息，敏感值（手机号）须由 PII 模式识别兜底
     */
    @Test
    void mpWrapperNestedParameterInlinedAndPiiRedacted() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        SlowSqlMonitorInterceptor interceptor = interceptor(5000, defaultPool(), notice);

        QueryWrapper<Map<String, Object>> wrapper = new QueryWrapper<>();
        wrapper.eq("mobile", "13812345678").eq("user_name", "zhangsan");
        // 触发 MP 3.5.x 参数格式化（真实执行时由 MyBatis 生成 SQL 片段完成，此处显式触发与之一致）
        wrapper.getSqlSegment();
        Map<String, Object> genvals = wrapper.getParamNameValuePairs();

        Map<String, Object> paramMap = new HashMap<>();
        paramMap.put("ew", wrapper);
        // MP 真实形态：BoundSql 的 propertyName 为 ew.paramNameValuePairs.MPGENVALx（合成名，不含字段名）
        String[] wrapperProps = genvals.keySet().stream()
                .map(k -> "ew.paramNameValuePairs." + k)
                .toArray(String[]::new);
        MappedStatement statement = ms("SELECT * FROM t_user WHERE mobile = ? AND user_name = ?", wrapperProps);

        Invocation inv = queryInvocation(statement, paramMap, 0, new RuntimeException("boom"));
        assertThrows(RuntimeException.class, () -> interceptor.intercept(inv));

        SqlMonitorMessage msg = awaitOne(notice.received, 3000);
        // 嵌套取值成功：两个值都被内联（非 NULL 占位）
        assertFalse(msg.getSql().contains("NULL"), "nested MPGENVAL values must be resolved: " + msg.getSql());
        assertTrue(msg.getSql().contains("'zhangsan'"), "normal wrapper value must be inlined: " + msg.getSql());
        // PII 兜底：合成名不携带字段名，手机号须由模式识别脱敏
        assertFalse(msg.getSql().contains("13812345678"), "PII in wrapper must be redacted: " + msg.getSql());
        assertTrue(msg.getSql().contains("[REDACTED]"), msg.getSql());
    }

    @Test
    void poolSaturationDoesNotBlockMainThread() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        ExecutorService tinyPool = newPool(3, 6, 2);
        SlowSqlMonitorInterceptor interceptor = interceptor(1, tinyPool, notice);

        // 塞满池：6 线程忙 + 队列 2
        CountDownLatch block = new CountDownLatch(1);
        for (int i = 0; i < 8; i++) {
            try {
                tinyPool.execute(() -> {
                    try {
                        block.await();
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (RejectedExecutionException ignored) {
            }
        }
        try {
            long t0 = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                Invocation inv = queryInvocation(ms("SELECT 1 FROM dual"), null, 3, null);
                assertNotNull(interceptor.intercept(inv));
            }
            long costMs = (System.nanoTime() - t0) / 1_000_000L;
            assertTrue(costMs < 3000, "saturated pool must not block main thread, cost=" + costMs + "ms");
        } finally {
            block.countDown();
        }
    }

    @Test
    void shutdownPoolQueryStillWorks() throws Throwable {
        RecordingNoticeService notice = new RecordingNoticeService();
        ExecutorService pool = defaultPool();
        pool.shutdown();
        SlowSqlMonitorInterceptor interceptor = interceptor(5000, pool, notice);

        // 停机窗口：查询照常返回，监控任务静默丢弃，主链路无异常
        Invocation inv = queryInvocation(ms("SELECT 1 FROM dual"), null, 0, null);
        assertNotNull(interceptor.intercept(inv));
    }

    // ==================== 基建 ====================

    private SlowSqlMonitorInterceptor interceptor(long thresholdMs, ExecutorService pool,
                                                  SendNoticeService notice) throws Exception {
        SlowSqlMonitorInterceptor i = new SlowSqlMonitorInterceptor();
        set(i, "monitorEnabled", true);
        set(i, "slowSqlThreshold", thresholdMs);
        set(i, "sendNoticeService", notice);
        set(i, "activeProfile", "dev");
        if (pool != null) {
            set(i, "executorService", pool);
        }
        return i;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = SlowSqlMonitorInterceptor.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private MappedStatement ms(String sql, String... paramNames) {
        Configuration configuration = new Configuration();
        List<ParameterMapping> mappings = new ArrayList<>();
        for (String p : paramNames) {
            mappings.add(new ParameterMapping.Builder(configuration, p, String.class).build());
        }
        SqlSource source = new org.apache.ibatis.builder.StaticSqlSource(configuration, sql, mappings);
        return new MappedStatement.Builder(configuration, "org.apollo.test.TestMapper.select",
                source, SqlCommandType.SELECT).build();
    }

    /**
     * 构造直接覆写 proceed 的 Invocation（模拟真实链路的执行语义，避开反射异常包装）
     */
    private Invocation queryInvocation(MappedStatement statement, Object param,
                                       long sleepMs, RuntimeException throwOnQuery) throws Exception {
        Method query = Executor.class.getMethod("query",
                MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class);
        return new Invocation(null, query,
                new Object[]{statement, param, RowBounds.DEFAULT, null}) {
            @Override
            public Object proceed() throws IllegalAccessException, InvocationTargetException {
                if (sleepMs > 0) {
                    try {
                        Thread.sleep(sleepMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                }
                if (throwOnQuery != null) {
                    throw throwOnQuery;
                }
                return Collections.emptyList();
            }
        };
    }

    private ExecutorService defaultPool() {
        return newPool(3, 6, 200);
    }

    private ExecutorService newPool(int core, int max, int queue) {
        ExecutorService pool = new ThreadPoolExecutor(core, max, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(queue), r -> new Thread(r, "slow-sql-monitor-test"),
                (r, executor) -> {
                    // 静默丢弃，与生产拒绝策略一致
                });
        managedPools.add(pool);
        return pool;
    }

    private SqlMonitorMessage awaitOne(List<SqlMonitorMessage> received, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            synchronized (received) {
                if (!received.isEmpty()) {
                    return received.get(0);
                }
            }
            Thread.sleep(10);
        }
        fail("no notification delivered within " + timeoutMs + "ms");
        return null;
    }

    /**
     * 记录型推送桩（直接实现接口，绕开日志格式化路径）
     */
    static class RecordingNoticeService implements SendNoticeService {
        final List<SqlMonitorMessage> received = Collections.synchronizedList(new ArrayList<>());
        final AtomicLong sendCount = new AtomicLong();

        @Override
        public void send(SqlMonitorMessage message) {
            sendCount.incrementAndGet();
            received.add(message);
        }
    }
}
