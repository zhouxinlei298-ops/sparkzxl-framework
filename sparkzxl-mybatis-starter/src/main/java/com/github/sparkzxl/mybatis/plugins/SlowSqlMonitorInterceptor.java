package com.github.sparkzxl.mybatis.plugins;

import cn.hutool.core.exceptions.ExceptionUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.type.TypeHandlerRegistry;
import com.github.sparkzxl.core.constant.enums.EnvironmentEnum;
import com.github.sparkzxl.core.thread.ThreadPoolExecutorFactory;
import com.github.sparkzxl.mybatis.send.SendNoticeService;
import com.github.sparkzxl.mybatis.send.SqlMonitorMessage;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;

import jakarta.annotation.PostConstruct;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * description: 拦截执行时间过长的sql语句并发送钉钉消息
 * <p>
 * 主链路安全性约定：常态 SQL 仅做 nanoTime 计时（零对象分配）；
 * 业务栈采样、SQL 参数解析、消息构建与推送全部仅在慢 SQL / SQL 异常场景触发，
 * 且除毫秒级以内的栈采样外均在监控线程池内执行，不阻塞业务执行链路。
 *
 * @author zhouxinlei
 * @since 2025-11-21 14:14:47
 */
@Intercepts({
        @Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}),
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class,
                RowBounds.class, ResultHandler.class})
})
@Slf4j
public class SlowSqlMonitorInterceptor implements Interceptor, DisposableBean {

    // ==================== 常量定义 ====================
    /**
     * 默认慢SQL阈值(毫秒)
     */
    private static final long DEFAULT_SLOW_SQL_THRESHOLD = 3000L;

    /**
     * 测试环境慢SQL阈值(毫秒)
     */
    private static final long TEST_ENV_SLOW_SQL_THRESHOLD = 6000L;

    /**
     * 堆栈跟踪最大行数
     */
    private static final int MAX_STACK_TRACE_LINES = 15;

    /**
     * 异常链最大遍历深度，防御自引用 cause
     */
    private static final int MAX_CAUSE_CHAIN_DEPTH = 20;

    /**
     * 需要过滤的框架包前缀
     */
    private static final String[] FRAMEWORK_PACKAGE_PREFIXES = {
            "org.apache.ibatis",
            "com.baomidou.mybatisplus",
            "com.mysql.cj.jdbc",
            "com.alibaba.druid",
            "net.sf.jsqlparser",
            "org.springframework",
            "java.lang.reflect",
            "sun.reflect",
            "com.sun.proxy"
    };

    /**
     * 敏感字段名关键字：按 propertyName 判定，命中即脱敏（覆盖 String 在内的所有参数类型）
     */
    private static final String[] SENSITIVE_FIELD_KEYWORDS = {
            "password", "passwd", "secret", "token", "credential",
            "idcard", "id_card", "mobile", "phone", "bankcard", "bank_card"
    };

    /**
     * PII 值模式兜底：MP wrapper 的合成参数名（MPGENVALx）不携带字段名，字段名判定失效，
     * 按值形态识别高确定性 PII（全匹配避免误杀普通业务串；覆盖手机号、身份证）
     */
    private static final Pattern[] PII_VALUE_PATTERNS = {
            Pattern.compile("^1[3-9]\\d{9}$"),
            Pattern.compile("^\\d{17}[\\dXx]$")
    };

    // ==================== 配置属性 ====================
    @Value("${database.slow-sql.threshold-ms:#{null}}")
    private Long configuredSlowSqlThreshold;

    @Value("${database.monitor.enabled:true}")
    private boolean monitorEnabled;

    // ==================== 依赖注入 ====================
    private SendNoticeService sendNoticeService;

    @Autowired
    private ApplicationContext applicationContext;

    private long slowSqlThreshold = DEFAULT_SLOW_SQL_THRESHOLD;

    // ==================== 线程池 ====================
    private ExecutorService executorService;

    private String activeProfile;

    /**
     * 因线程池饱和/停机窗口被丢弃的监控通知计数（拒绝策略内累加，投递成功时补报并清零）
     */
    private final AtomicLong discardedCount = new AtomicLong();

    /**
     * 构造函数
     * 初始配置使用默认值，实际值会在init()方法中从配置中加载
     */
    public SlowSqlMonitorInterceptor() {
        initThreadPool();
    }

    /**
     * 初始化线程池
     */
    private void initThreadPool() {
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(1, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        this.executorService = ThreadPoolExecutorFactory.getThreadPoolExecutor(
                3,
                6,
                200,
                "slow-sql-monitor-pool",
                (r, executor) -> {
                    discardedCount.incrementAndGet();
                    log.warn("Slow SQL monitor thread pool is saturated. Task discarded. " +
                                    "Pool size: {}, Active threads: {}, Queue size: {}, total discarded: {}",
                            executor.getPoolSize(), executor.getActiveCount(), executor.getQueue().size(),
                            discardedCount.get());
                    // 丢弃以保护主业务流程；丢弃量由下一次投递成功时补报
                });
    }

    /**
     * 初始化方法，根据环境调整慢SQL阈值
     */
    @PostConstruct
    public void init() {
        this.activeProfile = StringUtils.defaultIfEmpty(
                applicationContext.getEnvironment().getProperty("spring.profiles.active"), "dev");
        sendNoticeService = applicationContext.getBean(SendNoticeService.class);
        // 优先使用配置的阈值，如果没有配置，则根据环境设置默认值（复合 profile 如 "prod,x" 按段匹配）
        if (configuredSlowSqlThreshold != null && configuredSlowSqlThreshold > 0) {
            this.slowSqlThreshold = configuredSlowSqlThreshold;
        } else if (isProductionEnvironment()) {
            this.slowSqlThreshold = DEFAULT_SLOW_SQL_THRESHOLD;
        } else {
            this.slowSqlThreshold = TEST_ENV_SLOW_SQL_THRESHOLD;
        }

        log.info("Slow SQL monitor initialized. Environment: {}, Threshold: {}ms, Enabled: {}",
                activeProfile, slowSqlThreshold, monitorEnabled);
    }

    /**
     * 判断是否为生产环境（spring.profiles.active 支持 "prod,x" 复合值，按段匹配）
     */
    private boolean isProductionEnvironment() {
        if (StringUtils.isBlank(activeProfile)) {
            return false;
        }
        for (String profile : activeProfile.split(",")) {
            String p = profile.trim();
            if (StringUtils.equalsIgnoreCase(p, EnvironmentEnum.PRE.name())
                    || StringUtils.equalsIgnoreCase(p, EnvironmentEnum.PROD.name())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 将对象转换为SQL中的参数字符串
     *
     * @param propertyName 参数字段名，用于敏感字段判定
     * @param obj          参数值
     * @return SQL参数字符串
     */
    private static String getParameterValue(String propertyName, Object obj) {
        if (isSensitivePropertyName(propertyName)) {
            return "[REDACTED]";
        }
        if (obj == null) {
            return "NULL";
        }
        if (obj instanceof String) {
            String raw = (String) obj;
            if (looksLikePii(raw)) {
                return "[REDACTED]";
            }
            // 对字符串中的单引号进行转义，防止SQL注入风险（仅用于日志显示）
            return "'" + escapeSqlString(raw) + "'";
        }
        if (obj instanceof Date) {
            DateFormat formatter = DateFormat.getDateTimeInstance(
                    DateFormat.DEFAULT, DateFormat.DEFAULT, Locale.getDefault());
            return "'" + formatter.format(obj) + "'";
        }
        if (obj instanceof Calendar) {
            return getParameterValue(propertyName, ((Calendar) obj).getTime());
        }
        if (obj instanceof Enum) {
            // 枚举类型使用其名称
            return "'" + ((Enum<?>) obj).name() + "'";
        }
        if (obj instanceof Number || obj instanceof Boolean) {
            return obj.toString();
        }
        // 其他类型，返回简化的对象表示
        return getSafeObjectRepresentation(obj);
    }

    /**
     * 安全转义SQL字符串，避免日志注入
     */
    private static String escapeSqlString(String str) {
        if (str == null) {
            return null;
        }
        // 限制字符串长度，避免过长的日志
        String truncated = StringUtils.abbreviate(str, 200);
        // 转义单引号
        return truncated.replace("'", "''");
    }

    /**
     * 获取对象的安全表示，避免敏感信息泄露和过长内容
     */
    private static String getSafeObjectRepresentation(Object obj) {
        if (obj == null) {
            return "null";
        }

        String str = obj.toString();
        // 值级敏感词兜底检查
        if (isSensitiveField(str)) {
            return "[REDACTED]";
        }

        // 限制字符串长度
        return StringUtils.abbreviate(str, 100);
    }

    /**
     * 值级敏感词兜底检查（主判定在 {@link #isSensitivePropertyName}，按字段名判定）
     */
    private static boolean isSensitiveField(String value) {
        if (StringUtils.isBlank(value)) {
            return false;
        }

        // 简单的敏感信息检测，可以根据需要扩展
        String lowerValue = value.toLowerCase();
        return lowerValue.contains("password") ||
                lowerValue.contains("secret") ||
                lowerValue.contains("token") ||
                lowerValue.contains("key");
    }

    /**
     * 按字段名判定敏感参数：覆盖 String 在内的所有参数类型
     */
    private static boolean isSensitivePropertyName(String propertyName) {
        if (StringUtils.isBlank(propertyName)) {
            return false;
        }
        String lowerName = propertyName.toLowerCase();
        for (String keyword : SENSITIVE_FIELD_KEYWORDS) {
            if (lowerName.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 值形态 PII 识别（合成参数名场景的字段名判定兜底）
     */
    private static boolean looksLikePii(String value) {
        if (StringUtils.isBlank(value) || value.length() > 19) {
            return false;
        }
        for (Pattern pattern : PII_VALUE_PATTERNS) {
            if (pattern.matcher(value).matches()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        // 如果监控被禁用，直接执行并返回（常态路径零开销）
        if (!monitorEnabled) {
            return invocation.proceed();
        }

        long startNanos = System.nanoTime();
        boolean success = true;
        try {
            // 执行原始方法
            return invocation.proceed();
        } catch (Exception e) {
            success = false;
            long executeTime = (System.nanoTime() - startNanos) / 1_000_000L;
            // 异步处理SQL异常（只传引用，cause 链格式化在监控线程内完成）
            if (shouldMonitorException(e)) {
                handleSqlExceptionAsync(invocation, e, executeTime);
            }
            throw e;
        } finally {
            // 无论成功失败，都记录执行时间
            long executeTime = (System.nanoTime() - startNanos) / 1_000_000L;
            if (success && executeTime >= slowSqlThreshold) {
                // 慢SQL：proceed 已返回，内部执行帧已弹栈，业务调用帧仍在当前线程栈上——同步采样（微秒级）
                handleSlowSqlAsync(invocation, executeTime, captureBusinessFrames());
            }
        }
    }

    /**
     * 在当前线程（业务调用链上）采样业务栈帧。仅慢 SQL 场景调用，常态路径零开销。
     */
    private StackTraceElement[] captureBusinessFrames() {
        return Arrays.stream(Thread.currentThread().getStackTrace())
                .filter(this::isRelevantStackElement)
                .limit(MAX_STACK_TRACE_LINES)
                .toArray(StackTraceElement[]::new);
    }

    /**
     * 判断是否应该监控该异常：仅排除线程中断类；超时类异常（连接/读超时）必须告警
     */
    private boolean shouldMonitorException(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof InterruptedException) {
                return false;
            }
        }
        return true;
    }

    /**
     * 统一提交监控任务：拒绝策略已计数；此 catch 防御 executor 被替换为抛出型策略后异常外泄主链路
     */
    private void submitMonitorTask(Runnable task) {
        try {
            CompletableFuture.runAsync(task, executorService)
                    .exceptionally(ex -> {
                        log.error("Slow SQL notification task failed", ex);
                        return null;
                    });
        } catch (RejectedExecutionException e) {
            // 防御路径：当前拒绝策略为静默丢弃不会走到这里
            discardedCount.incrementAndGet();
        }
    }

    /**
     * 异步处理慢SQL
     */
    private void handleSlowSqlAsync(Invocation invocation, long executeTime, StackTraceElement[] businessFrames) {
        if (!monitorEnabled) {
            return;
        }

        submitMonitorTask(() -> processSlowSqlNotification(invocation, executeTime, businessFrames));
    }

    /**
     * 实际处理慢SQL通知（监控线程内执行）
     */
    private void processSlowSqlNotification(Invocation invocation, long executeTime,
                                            StackTraceElement[] businessFrames) {
        try {
            MappedStatement mappedStatement = (MappedStatement) invocation.getArgs()[0];
            Object parameter = invocation.getArgs().length > 1 ? invocation.getArgs()[1] : null;

            String sqlId = mappedStatement.getId();
            BoundSql boundSql = mappedStatement.getBoundSql(parameter);
            Configuration configuration = mappedStatement.getConfiguration();

            // 解析SQL
            String sql = parseSql(configuration, boundSql);
            // 构建并发送消息
            SqlMonitorMessage message = buildSlowSqlMessage(sqlId, sql, executeTime, businessFrames);
            deliver(message);
        } catch (Exception e) {
            log.error("Failed to process slow SQL notification", e);
        }
    }

    /**
     * 异步处理SQL异常
     */
    private void handleSqlExceptionAsync(Invocation invocation, Throwable throwable, long executeTime) {
        if (!monitorEnabled) {
            return;
        }

        submitMonitorTask(() -> processSqlExceptionNotification(invocation, throwable, executeTime));
    }

    /**
     * 实际处理SQL异常通知（监控线程内执行）
     */
    private void processSqlExceptionNotification(Invocation invocation, Throwable throwable, long executeTime) {
        try {
            MappedStatement mappedStatement = (MappedStatement) invocation.getArgs()[0];
            Object parameter = invocation.getArgs().length > 1 ? invocation.getArgs()[1] : null;
            String sqlId = mappedStatement.getId();
            BoundSql boundSql = mappedStatement.getBoundSql(parameter);
            Configuration configuration = mappedStatement.getConfiguration();
            // 解析SQL
            String sql = parseSql(configuration, boundSql);
            // 构建并发送消息
            SqlMonitorMessage message = buildExceptionMessage(sqlId, sql, throwable, executeTime);
            deliver(message);
        } catch (Exception ex) {
            log.error("Failed to process SQL exception notification", ex);
        }
    }

    /**
     * 投递消息；投递成功时补报此前因饱和/停机被丢弃的通知量
     */
    private void deliver(SqlMonitorMessage message) {
        sendNoticeService.send(message);
        long dropped = discardedCount.getAndSet(0);
        if (dropped > 0) {
            log.warn("Previously dropped {} slow-sql/exception notifications (pool saturation or shutdown)", dropped);
        }
    }

    /**
     * 构建慢SQL消息
     *
     * @param businessFrames 业务调用帧（主线程同步采样，非 null）
     */
    private SqlMonitorMessage buildSlowSqlMessage(String sqlId, String sql, long executeTime,
                                                  StackTraceElement[] businessFrames) {
        SqlMonitorMessage message = new SqlMonitorMessage();
        message.setType(Type.SLOW_SQL);
        message.setSqlId(sqlId);
        message.setSql(sql);
        message.setExecuteTime(executeTime);
        // checkTime 语义为耗时（ms）：慢 SQL 即执行耗时
        message.setCheckTime(executeTime);
        message.setStackTrace(renderStackTrace(businessFrames));
        return message;
    }

    /**
     * 构建异常消息：exceptionMsg 携带完整 cause 链（保留 MyBatis 顶层语义块），stackTrace 取 rootCause 全栈
     */
    private SqlMonitorMessage buildExceptionMessage(String sqlId, String sql, Throwable throwable, long executeTime) {
        SqlMonitorMessage message = new SqlMonitorMessage();
        message.setType(Type.SQL_EXCEPTION);
        message.setSqlId(sqlId);
        message.setSql(sql);
        message.setExceptionMsg(formatExceptionChain(throwable));
        // checkTime 语义为耗时（ms）：异常 SQL 即失败耗时
        message.setCheckTime(executeTime);
        message.setStackTrace(getRelevantStackTrace(ExceptionUtil.getRootCause(throwable)));
        return message;
    }

    /**
     * 格式化完整异常链：顶层异常语义 + 逐层 Caused by（顶层往往是 MyBatis 包装异常，含 SQL 定位上下文）
     */
    private String formatExceptionChain(Throwable throwable) {
        if (throwable == null) {
            return "Unknown SQL exception";
        }
        StringBuilder sb = new StringBuilder(256);
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < MAX_CAUSE_CHAIN_DEPTH) {
            if (depth > 0) {
                sb.append("Caused by: ");
            }
            sb.append(current.getClass().getName())
                    .append(": ")
                    .append(StringUtils.defaultIfEmpty(current.getMessage(), "<no message>"))
                    .append('\n');
            current = current.getCause();
            depth++;
        }
        return sb.toString().trim();
    }

    /**
     * 高效解析SQL，替换占位符为实际参数值
     *
     * @param configuration mybatis配置信息
     * @param boundSql      mybatis存放sql信息的对象
     * @return 实际执行的sql语句（解析失败时降级为压缩空白后的原始 SQL）
     */
    private String parseSql(Configuration configuration, BoundSql boundSql) {
        // 空白压缩在 try 外执行（不易抛出），保证降级时原始 SQL 可用
        String sql = boundSql.getSql().replaceAll("[\\s]+", " ").trim();
        try {
            Object parameterObject = boundSql.getParameterObject();
            List<ParameterMapping> parameterMappings = boundSql.getParameterMappings();

            if (parameterObject == null || CollectionUtils.isEmpty(parameterMappings)) {
                return sql;
            }

            // 收集所有参数值
            List<String> parameterValues = extractParameterValues(configuration, boundSql, parameterObject, parameterMappings);

            // 替换占位符
            return replacePlaceholders(sql, parameterValues);
        } catch (Exception e) {
            log.error("Error parsing SQL parameters, fallback to raw sql", e);
            return sql;
        }
    }

    /**
     * 提取参数值（携带字段名供脱敏判定）
     */
    private List<String> extractParameterValues(Configuration configuration,
                                                BoundSql boundSql,
                                                Object parameterObject,
                                                List<ParameterMapping> parameterMappings) {
        List<String> parameterValues = new ArrayList<>(parameterMappings.size());
        TypeHandlerRegistry typeHandlerRegistry = configuration.getTypeHandlerRegistry();

        if (typeHandlerRegistry.hasTypeHandler(parameterObject.getClass())) {
            // 单参数场景字段名不可得，不参与字段名脱敏
            parameterValues.add(getParameterValue(null, parameterObject));
        } else {
            MetaObject metaObject = configuration.newMetaObject(parameterObject);
            for (ParameterMapping pm : parameterMappings) {
                String propertyName = pm.getProperty();
                Object value = extractParameterValue(metaObject, boundSql, propertyName);
                parameterValues.add(getParameterValue(propertyName, value));
            }
        }
        return parameterValues;
    }

    /**
     * 提取单个参数值
     */
    private Object extractParameterValue(MetaObject metaObject, BoundSql boundSql, String propertyName) {
        if (metaObject.hasGetter(propertyName)) {
            return metaObject.getValue(propertyName);
        } else if (boundSql.hasAdditionalParameter(propertyName)) {
            return boundSql.getAdditionalParameter(propertyName);
        } else {
            return null;
        }
    }

    /**
     * 替换SQL中的占位符
     *
     * @param sql             sql
     * @param parameterValues 参数值列表
     * @return String
     */
    private String replacePlaceholders(String sql, List<String> parameterValues) {
        // 添加边界检查
        if (StringUtils.isBlank(sql) || CollectionUtils.isEmpty(parameterValues)) {
            return sql;
        }

        // 预估容量，避免频繁扩容
        StringBuilder sb = new StringBuilder(sql.length() + parameterValues.size() * 16);
        int index = 0;
        int start = 0;

        // 遍历SQL，替换占位符
        for (int i = 0; i < sql.length(); i++) {
            if (sql.charAt(i) == '?') {
                if (index < parameterValues.size()) {
                    // 添加 ? 之前的字符串
                    sb.append(sql, start, i);
                    // 添加替换值
                    sb.append(parameterValues.get(index++));
                    // 更新下次复制的起始位置
                    start = i + 1;
                }
                // 如果参数不够用了，后面的 ? 就保持原样或者可以根据需求处理
            }
        }

        // 添加最后一个 ? 之后剩余的 SQL 部分
        sb.append(sql, start, sql.length());

        return sb.toString();
    }

    /**
     * 渲染业务帧列表为堆栈文本（慢SQL场景）
     */
    private String renderStackTrace(StackTraceElement[] frames) {
        if (ArrayUtils.isEmpty(frames)) {
            return "No business stack frames captured";
        }
        StringBuilder sb = new StringBuilder("Business Stack Trace:\n");
        for (StackTraceElement element : frames) {
            sb.append("\tat ").append(element).append('\n');
        }
        return sb.toString().trim();
    }

    /**
     * 获取相关的堆栈信息：从栈顶开始按前缀过滤业务帧；过滤后为空则回退原始栈（保留抛出点上下文）
     */
    private String getRelevantStackTrace(Throwable throwable) {
        if (throwable == null) {
            return StringUtils.EMPTY;
        }
        StackTraceElement[] elements = throwable.getStackTrace();
        if (ArrayUtils.isEmpty(elements)) {
            return StringUtils.EMPTY;
        }

        List<StackTraceElement> relevantElements = new ArrayList<>(MAX_STACK_TRACE_LINES);
        for (StackTraceElement element : elements) {
            if (isRelevantStackElement(element)) {
                relevantElements.add(element);
                if (relevantElements.size() >= MAX_STACK_TRACE_LINES) {
                    break;
                }
            }
        }

        StringBuilder sb = new StringBuilder("Relevant Stack Trace:\n");
        if (relevantElements.isEmpty()) {
            // 全部为框架帧时回退原始栈，保留抛出点上下文
            sb.append("(no business frame after filtering, fallback to raw frames)\n");
            int limit = Math.min(elements.length, MAX_STACK_TRACE_LINES);
            for (int i = 0; i < limit; i++) {
                sb.append("\tat ").append(elements[i]).append('\n');
            }
        } else {
            for (StackTraceElement element : relevantElements) {
                sb.append("\tat ").append(element).append('\n');
            }
            if (relevantElements.size() >= MAX_STACK_TRACE_LINES && elements.length > relevantElements.size()) {
                sb.append("\t... (more stack frames omitted)\n");
            }
        }
        return sb.toString().trim();
    }

    /**
     * 判断堆栈元素是否相关（是否业务代码）
     */
    private boolean isRelevantStackElement(StackTraceElement element) {
        String className = element.getClassName();

        // 过滤框架包
        for (String prefix : FRAMEWORK_PACKAGE_PREFIXES) {
            if (className.startsWith(prefix)) {
                return false;
            }
        }
        // 过滤当前类（含内部采样链）
        return !className.equals(SlowSqlMonitorInterceptor.class.getName());
    }

    @Override
    public Object plugin(Object target) {
        if (target instanceof Executor) {
            return Plugin.wrap(target, this);
        }
        return target;
    }

    /**
     * Spring 装配路径不会调用此方法（Configuration#addInterceptor 不走 properties），保留仅为 MyBatis 插件契约兼容
     */
    @Deprecated
    @Override
    public void setProperties(Properties properties) {
        // 保留扩展性，可以根据需要添加配置
        String thresholdStr = properties.getProperty("slowSqlThreshold");
        if (StringUtils.isNotEmpty(thresholdStr)) {
            try {
                long threshold = Long.parseLong(thresholdStr);
                if (threshold > 0) {
                    this.slowSqlThreshold = threshold;
                }
            } catch (NumberFormatException e) {
                log.warn("Invalid slowSqlThreshold value: {}", thresholdStr);
            }
        }

        String enabledStr = properties.getProperty("enabled");
        if (StringUtils.isNotEmpty(enabledStr)) {
            this.monitorEnabled = Boolean.parseBoolean(enabledStr);
        }
    }

    /**
     * 应用关闭时优雅停止线程池
     */
    @Override
    public void destroy() throws Exception {
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
            log.info("Slow SQL monitor thread pool has been shutdown gracefully");
        }
    }

    /**
     * SQL监控类型枚举
     */
    public enum Type {
        /**
         * 慢sql
         */
        SLOW_SQL,
        /**
         * SQL异常
         */
        SQL_EXCEPTION
    }
}
