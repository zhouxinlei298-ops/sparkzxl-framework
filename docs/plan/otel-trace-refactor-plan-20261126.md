# OTel 单一实现改造方案（sparkzxl-framework 2.0.1 主线）

状态：**方案，未实施**。本文只定义改动范围、顺序与验收门禁；实施前需单独确认。

基线：`feature-2.0.1`（`sparkzxl-framework` 2.0.1-SNAPSHOT）。`feature-2.0.2` 作废（保留分支供历史查阅，不再作为开发基线）。

## 0. 决策记录（2026-11-26）

| # | 决策 | 影响 |
| --- | --- | --- |
| D1 | 框架只保留 OpenTelemetry 一种实现，SkyWalking 代码与依赖移除 | 删 `apm-toolkit-*`、`TraceTypeEnum`、两个 SkyWalking/Local 实现 |
| D2 | `spring.trace.type` **整体删除**（不是保留 `otel` 值）；trace id 只来自 `Span.current()`，未挂 agent **无 trace id、不本地生成** | 本地/单测日志无 trace 字段；是否挂 agent 由部署决定 |
| D3 | trace 不写入 `RequestLocalContextHolder`；`traceId()` 保留一版**只读投影**后删除 | 业务快照不再携带观测字段 |
| D4 | OTel Context 由 **`OtelContextContributor`** 传播（原 `TracingContextTaskDecorator` 方案已被 D42 取代） | `@Async` 的 trace 传播不依赖 agent 覆盖 |
| D5 | `sparkzxl-gateway-plugin` **整体退役**（工作区无消费者） | 连带移除 `TraceFilter`，Reactor 不在范围 |
| D6 | 版本保留 `2.0.1-SNAPSHOT`，是否升正式版另行评估 | Breaking 变更在 release note 标注 |
| D7 | `feature-2.0.2` 作废，保留分支不删 | 2.0.1 为主线 |
| D8 | `spring.trace.enabled=false` = **完全不碰 trace**（无 bean 时 `BootContextFilter` 整段跳过，含 header 兜底） | 语义与部署文档 `off` 模式对齐 |
| D9 | 允许改 core 工厂；但 `spark-iam-server` 直接调用 `getThreadPoolExecutor`，**旧签名必须保留**（实现方式见 D22：Spring 查找，不加重载） | core 工厂与 boot-starter 共用同一个 decorator |
| D10 | span 有效时**抑制** legacy `traceId` header，只走 `traceparent` | 避免下游收到两套 id |
| D11 | 分批合入：第 0 片 + 第 1a 片（纯增量）先合；breaking 片（1b）等 6 个消费方协调窗口 | 不阻塞、不偷偷升级 |
| D12 | `SpringContextUtils.getTraceId()` 把 `null` **归一为 `""`**（`getSpanId()` 保持可空） | 避免调用方 NPE |
| D13 | 文档站移除 SkyWalking 侧边栏链接（`forward/222` 已是失效占位），组件文档加迁移说明 | 代码已删，文档不再教人接 SkyWalking |
| D14 | `XxlJobLogEventConsumer` 的 `"N/A"` 改为空串 | 全局不再有 `"N/A"` 语义 |
| D15 | 第 1 片前**实测** Filter 阶段 `Span.current()` 是否有效 | 整个方案的地基 |
| D16 | 第 1 片拆为 **1a（纯增量）** 与 **1b（breaking）**；1a 可先合，1b 等协调窗口 | 不阻塞、不偷偷升级 |
| D17 | `tid` **硬切**：不保留过渡别名，日志键只有 `trace_id` | 覆盖 `%X{tid}` 的消费者同版失效，release note 标注 |
| D18 | agent 版本钉 **`v2.34.0`**（2026-11-18 发布，官方仍标 Java 8+） | 兼容矩阵与 sha256 以它为基线，实测有回归再降 2.33.x |
| D19 | Filter 阶段 span 有效性用**临时日志**实测（本地分支加一行，验证后丢弃） | 结论留证（日志行） |
| D20 | breaking 清单落 **仓库根 `RELEASE-NOTES.md`** | 6 个消费方升级时可直接引用 |
| D21 | 未覆盖线程池（自定义 `@Async("qualifier")`、`@Scheduled`、XXL-Job）**只文档标注，代码不动** | 不保证传播，按需后续 wrap |
| D22 | core 工厂通过 `SpringContextUtils.getBeanProvider(TaskDecorator.class)` 解析 decorator，取不到回退 `ContextTaskDecorator`；**三个旧签名不变** | 调用方零改动、自动获得 OTel decorator；context 未就绪时回退 plain |
| D23 | 新开 `feature-2.0.1-otel`；第 0 片与 1a 片先合回 `feature-2.0.1`，breaking 片（1b）留分支，协调窗口合回 | 6 个消费方不会被动构建到半成品 |
| D24 | `CompletableFuture` common pool 传播不保证，记为已知限制；需要时在调用点 `Context.current().wrap(...)` | 不把业务代码拖进本次改造 |
| D25 | 验证矩阵采用 8 条断言（请求线程 / `@Async` 默认 / 自建未 instrument executor / `CompletableFuture` / `new Thread` / `@Scheduled`·XXL-Job / MDC 无残留 / 只读投影一致） | 实测前先定通过标准 |
| D26 | `RELEASE-NOTES.md` 由本方案起草，用户在协调窗口通知 6 个消费方 | 清单与实施同源 |
| D27 | 跨服务 trace **只走 `traceparent`**；`traceId` header 彻底退役，未接入 agent 的下游必须解析 W3C 头（否则该边界 trace 断开，按设计） | 不保留并行 trace 通道，避免「哪条是真相」模糊 |
| D28 | Dubbo `RequestContextFilter` **保留为宿主**，但 attachment 读写改为**委托 `RpcContextPropagation`**（不再手写整 map）；业务上下文由 RPC contributor 序列化 | 支撑 Q44；整 map 白名单化另开任务 |
| D29 | 异步 RPC 回调（Dubbo async、`CompletableFuture` 组合）**纳入验证矩阵** | 异步 RPC 是 `trace_id` 丢失高发区 |
| D30 | 部署文档新增 **§11.7 RPC 传播分工**（Dubbo / Feign / RestTemplate 谁负责什么） | 接入标准的一部分 |
| D31 | TTL **作为传播机制退役**：全工作区无 `TtlExecutors` / `TtlRunnable` 包装，TTL 从未真正参与传播；剔除 MDC 适配器 + initializer + `spring.factories` 注册 + 未使用 import；**依赖保留**给 `OssClientContextHolder` / `ExcelListener` / `DefaultDataScopeLineExecutor` | 三个 holder 是否迁出 TTL 另开任务（需验证 `InheritableThreadLocal` 语义） |
| D32 | `BootContextFilter` 增加 `upstream_trace_id` MDC 键，**长期**保存入站 `traceId` 头（仅关联，不参与 trace 判定） | 生产网关长期不发送 `traceparent`，这是唯一跨边界关联手段 |
| D33 | 生产网关长期是 `apollo-gateway`（旧，冻结）；`apollo-gateway-server` 是无关的独立实现，**不在任何范围** | 网关边界为永久边界 |
| D34 | 服务**不**通过响应头回传 trace id；服务日志同时记录 `trace_id` 与 `upstream_trace_id` | 检索链：网关日志 → `upstream_trace_id` 搜服务日志 → `trace_id` 查后端 |
| D35 | 生产网关 `apollo-gateway` 的 traceId 设计**一并修正**（详见 §9） | 仅 `apollo-gateway`；`apollo-gateway-proxy` 已废弃 |
| D36 | 网关修正方式：**挂 OTel agent + 最小代码**（`MDCFilter` 读 `Span.current()`、去 `TraceTypeEnum`、去 SkyWalking toolkit） | 与全工作区标准一致，`traceparent` 由 agent 注入 |
| D37 | 网关 legacy `traceId` 头**过渡期保留**，值等于 OTel trace id；下游全部 OTel 后删除 | 非 OTel 下游仍可关联，且不会出现两套 id |
| D38 | 顺序：**先改 `apollo-gateway`（去枚举），再执行 1b 删枚举** | 否则网关编译失败 |
| D39 | `apollo-gateway-proxy` **废弃**，不在任何范围；删 `TraceTypeEnum` 会使其编译失败，按废弃处理 | 不修、不迁、不验收 |
| D40 | contributor 契约与传播器放 **`sparkzxl-spi`**（`@SPI` / `@Join` / `ExtensionLoader.getJoins()`），**不用裸 ServiceLoader**；注册文件为 `META-INF/<接口全限定名>` | core 已依赖 spi；注册按模块自治 |
| D41 | `opentelemetry-api` 在 `sparkzxl-core` 改为 **非 optional**；`OtelContextContributor` 放 core；boot-starter / feign-resilience4j 不再声明 OTel 依赖 | 业务服务无需引 OTel pom |
| D42 | 删除计划中的 `TracingContextTaskDecorator`（`OtelContextContributor` 覆盖） | 少一个类、少一层继承 |

## 1. 目标与非目标

目标：

1. 框架只保留 OpenTelemetry 一种追踪实现，移除 SkyWalking 代码与依赖。
2. 日志 MDC 键从 `tid` 切到 `trace_id`，与 OTel Java Agent 的 logback-mdc 注入同名。
3. trace 真值只来自 `Span.current()`；**不再生成本地 id**——未挂 agent 时没有 trace id（是否挂 agent 是部署期决定）。
4. 线程跳转时显式传播 OTel Context，不依赖 agent 是否覆盖某个 executor。
5. trace 不写入业务上下文 `RequestLocalContextHolder`；保留一版只读投影后删除。
6. 退役 `sparkzxl-gateway-plugin` 模块：工作区无消费者，`apollo-gateway`（旧）与 `apollo-gateway-server`（新）均不依赖它。

非目标（另开任务）：

- `apollo-gateway-server` 是与框架**无关的独立实现**（`spark/apollo-gateway-server`），不依赖 `sparkzxl-framework`，**不在本方案任何范围**（也不是后续任务）；其 `apm-toolkit-webflux` 依赖由它自己维护。生产网关长期是 `apollo-gateway`（旧，已冻结新能力）。
- `work-framework/phoenix-framework` 有同一套 SkyWalking 设计，本方案不处理对齐。
- `work-apollo/apollo-gateway-proxy` **已废弃**，不在任何范围；删 `TraceTypeEnum` 会使其编译失败，按废弃处理。
- 版本号：已定**保留 `2.0.1-SNAPSHOT`**；是否升正式版 `2.0.1` 待改动范围稳定后另行评估（见 §8）。
- Sleuth / Zipkin 客户端支持：不做（Sleuth 走 W3C 互通，Zipkin 只作为 collector 后端）。

## 2. 变更总览

| 分组 | 文件数 | 性质 |
| --- | --- | --- |
| 依赖（3 个 pom） | 3 | 删 SkyWalking；core 加 `opentelemetry-api`（非 optional） |
| `sparkzxl-spi` | 8 | 线程 + RPC 契约、ContextSnapshot / ContextScope、两个传播器、单测 |
| `sparkzxl-core` | 15 | 5 改 + 4 新 + 1 注册 + 3 删 + 2 测试 |
| `sparkzxl-boot-starter` | 4 | 装配、过滤器、线程池 decorator（无 OTel 依赖） |
| `sparkzxl-log-starter` | 11 | pattern、删 3 个 layout、2 个 listener、TTL 适配器 2 个 + spring.factories |
| `sparkzxl-rpc` | 9 | Feign asSupplier、Dubbo LB、Dubbo/HTTP RPC contributor + 注册、RequestContextFilter、2 个 interceptor |
| `sparkzxl-datasource-starter` | 2 | `DataSourceContextContributor` + 注册文件 |
| `sparkzxl-job-executor-starter` | 1 | `XxlJobLogEventConsumer` 的 `"N/A"` → `""`（D14） |
| 退役（`sparkzxl-gateway-plugin`） | 1 个模块 | 2 个子模块整体删除 |
| **合计（代码）** | **53 + 1 个模块** | 修改 24 / 新增 21 / 删除 8 |
| 文档与发布说明（另计） | 3 | `_sidebar.md` / `docs/README.md` 的 SkyWalking 链接清理（D13）+ `RELEASE-NOTES.md`（D20） |

## 3. 逐文件 diff 范围

### 3.1 依赖（3 个 pom）

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `sparkzxl-dependencies/pom.xml` | 修改 | `<apm-toolkit-trace.version>9.5.0</apm-toolkit-trace.version>` → `<opentelemetry.version>1.45.0</opentelemetry.version>`；删除 `apm-toolkit-logback-1.x` / `apm-toolkit-trace` / `apm-toolkit-webflux` 三条 dependencyManagement；新增 `io.opentelemetry:opentelemetry-api` |
| `sparkzxl-core/pom.xml` | 修改 | 删 `apm-toolkit-trace`；新增 `io.opentelemetry:opentelemetry-api` **非 optional**（D41：OTel 是核心能力，所有下游传递获得） |
| `sparkzxl-log-starter/pom.xml` | 修改 | 删 `apm-toolkit-logback-1.x`、`apm-toolkit-trace` |

> `sparkzxl-boot-starter` 与 `sparkzxl-feign-resilience4j-starter` **不再需要**声明 OTel 依赖：core 的 `opentelemetry-api` 非 optional，传递获得。

### 3.2 sparkzxl-spi（契约与传播器）

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `sparkzxl-spi/src/main/java/com/github/sparkzxl/spi/context/ContextContributor.java` | **新增** | `@SPI` 接口：`int order()`；`ContextSnapshot.Part capture()`；`ContextScope restore(Part)`（`Part` / `ContextScope` 为顶层类） |
| `.../context/ContextSnapshot.java` | **新增** | 不可变快照，持有各 contributor 的 `Part` 与顺序（`Part` 为顶层类） |
| `.../context/ContextScope.java` | **新增** | 恢复作用域；`close()` 逆序清理；命名为 `ContextScope`，避免与 `io.opentelemetry.context.Scope` 混淆 |
| `.../context/ContextPropagation.java` | **新增** | `captureAll()` / `open(snapshot)` / `wrap(Supplier / Runnable / Callable)`；用 `ExtensionLoader.getJoins()` 加载，按 `order()` 排序；逐实例 try/catch 隔离；启动打印注册结果 |
| `.../context/RpcContextContributor.java` | **新增** | `@SPI` 接口：`int order()`；`Map<String,String> serialize()`；`void deserialize(Map<String,String>)`——RPC 跨进程，与线程级 `ContextContributor` 分开 |
| `.../context/RpcContextPropagation.java` | **新增** | `serializeAll()` / `deserialize(payload)`；按 order 合并、失败隔离；启动打印注册结果 |

### 3.3 sparkzxl-core（默认 contributor + 清理）

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `core/.../constant/BaseContextConstants.java` | 修改 | `LOG_TRACE_ID`：`"tid"` → `"trace_id"` |
| `core/.../context/TraceIdContext.java` | 修改 | 保留 `getTraceId()` / `type()`；新增 `default fromSpan()` / `getSpanId()` / `isValid()` |
| `core/.../context/OtelTraceIdContext.java` | **新增** | span 有效 → traceId/spanId；无效 → `null`（不本地生成）；`type()` = `otel` / `none` |
| `core/.../context/MdcContextContributor.java` | **新增** | `order=0`；capture `MDC.getCopyOfContextMap()`；restore `setContextMap`；cleanup 恢复 capture 前的快照（不全局 clear） |
| `core/.../context/RequestContextContributor.java` | **新增** | `order=10`；capture `RequestContextHelper.capture()`；restore `restore()`；cleanup `reset()` |
| `core/.../context/OtelContextContributor.java` | **新增** | `order=-100`（最外层）；capture `Context.current()`；restore `makeCurrent()` → `ContextScope`；cleanup 关 scope |
| `core/.../context/SkywalkingTraceIdContext.java` | **删除** | — |
| `core/.../context/LocalTraceIdContext.java` | **删除** | — |
| `core/.../constant/enums/TraceTypeEnum.java` | **删除（有前置）** | 被 `apollo-gateway` 引用；先完成 §9 的 G1 |
| `core/.../spring/SpringContextUtils.java` | 修改 | `getBean` → `getBeanProvider().getIfAvailable()`；`null` 归一为 `""`；新增 `getTraceIdContext()` |
| `core/.../thread/ThreadPoolExecutorFactory.java` | 修改 | 三个旧签名不变；内部 `getBeanProvider(TaskDecorator.class)` 解析，回退 `ContextTaskDecorator` |
| `core/.../context/ContextTaskDecorator.java` | 修改 | 改为 `ContextPropagation.captureAll()` + `open(snapshot)`；**删除**手写 MDC / tenant / `DynamicDataSourceContextHolder` 反射（数据源逻辑移入 §3.8） |
| `core/src/main/resources/META-INF/com.github.sparkzxl.spi.context.ContextContributor` | **新增** | 注册默认 contributor：`mdc` / `request` / `otel` |

### 3.4 sparkzxl-boot-starter

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `.../config/TraceAutoConfig.java` | 修改 | 单一 `TraceIdContext` bean；`spring.trace.enabled=false` 不装配；`spring.trace.type` 出现时 WARN（`Environment.containsProperty` 检测）；不再 import 已删类 |
| `.../properties/TraceProperties.java` | 修改 | 删 `type` 字段；只留 `enabled` |
| `.../filter/BootContextFilter.java` | 修改 | 无 bean 时整段跳过；有 bean 时 span 优先 → header 兜底；`MDC.put` 非空保护；删 `setTraceId`；新增 `upstream_trace_id` |
| `.../config/ThreadPoolAutoConfig.java` | 修改 | `taskDecorator()` 返回 `ContextTaskDecorator`（OTel 由 contributor 覆盖）；删未使用的 `TtlExecutors` import |

> **不再需要** `TracingContextTaskDecorator`（D42）与 boot-starter 的 OTel 依赖。

### 3.5 sparkzxl-log-starter

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `resources/logback-base.xml` | 修改 | `%X{tid}` → `%X{trace_id:-}`（console + file 两处）；删除 `<springProperty name="traceType" .../>`；`ConditionalTraceLayout` → `PatternLayout` |
| `resources/logback-appender-file.xml` | 修改 | `ConditionalTraceLayout` → `PatternLayout` |
| `resources/logback-appender-aliyun.xml` | 修改 | `<mdcFields>tenantId,tid</mdcFields>` → `tenantId,trace_id` |
| `layout/ConditionalTraceLayout.java` | **删除** | — |
| `layout/LocalTraceIdMDCPatternLogbackLayout.java` | **删除** | — |
| `layout/LocalMDCPatternConverter.java` | **删除** | 不再需要 `tid` 的 `TID: N/A` 特判 |
| `event/HttpRequestLogListener.java` | 修改 | 去 `ConsumerWrapper`；OTel Context 由 contributor 传播 |
| `event/OptLogListener.java` | 修改 | 同上 |
| `org/slf4j/TransmittableThreadLocalMdcAdapter.java` | **删除** | D31：适配器不产生传播能力（全工作区无 TTL 包装）；MDC 回到 logback 默认适配器 |
| `initializer/MdcContextAdapterInitializer.java` | **删除** | D31 |
| `META-INF/spring.factories` | 修改 | 删除 `MdcContextAdapterInitializer` 注册行 |

### 3.6 sparkzxl-rpc / feign-resilience4j

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `.../FeignCircuitBreakerInvocationHandler.java` | 修改 | `asSupplier` 改用 `ContextPropagation.captureAll()` + `open(snapshot)`（替代手写 MDC + `SupplierWrapper`）；fallback 同样包装 |
| `.../TracedRoundRobinLoadBalance.java` | 修改 | 读 `SpringContextUtils.getTraceId()`；空值时生成随机 key |
| `.../dubbo/filter/RequestContextFilter.java` | 修改 | 保留为宿主；attachment 读写改为 `RpcContextPropagation`（consumer `serializeAll()` → attachment；provider attachment → `deserialize()`） |
| `.../dubbo/context/DubboRpcContextContributor.java` | **新增** | 业务键序列化到 attachment `request-local-context`；trace 走 agent 的 `traceparent` attachment |
| `.../META-INF/com.github.sparkzxl.spi.context.RpcContextContributor`（dubbo） | **新增** | 注册 `dubbo=...DubboRpcContextContributor` |
| `.../distributed/cloud/http/HttpRpcContextContributor.java` | **新增** | 业务键序列化到 HTTP header；客户端侧 `deserialize` 空实现 |
| `.../META-INF/com.github.sparkzxl.spi.context.RpcContextContributor`（cloud） | **新增** | 注册 `http=...HttpRpcContextContributor` |
| `.../RestTemplateHeaderInterceptor.java` | 修改 | 业务头改由 `RpcContextPropagation.serializeAll()` 生成；legacy `traceId` 从 `getTraceId()` 取，`fromSpan()` 为真时抑制 |
| `.../FeignHeaderRequestInterceptor.java` | 修改 | 同上 |

### 3.7 sparkzxl-job-executor-starter

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `.../job/log/XxlJobLogEventConsumer.java` | 修改 | `getOrDefault(LOG_TRACE_ID, "N/A")` → `getOrDefault(LOG_TRACE_ID, "")`（D14：全局不再有 `"N/A"` 语义） |

### 3.8 sparkzxl-datasource-starter

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `.../context/DataSourceContextContributor.java` | **新增** | `order=100`；capture `DynamicDataSourceContextHolder`（缓存 MethodHandle，不再每次反射）；restore push；cleanup clear |
| `.../META-INF/com.github.sparkzxl.spi.context.ContextContributor` | **新增** | 注册 `dataSource=...DataSourceContextContributor` |

### 3.9 退役：`sparkzxl-gateway-plugin`

工作区核对（2026-11-26）：`sparkzxl-gateway-plugin` 在 `spark/sparkzxl-framework` 之外**无任何引用**；`work-apollo/apollo-gateway` 与 `spark/apollo-gateway-server` 均不依赖它；`sparkzxl-dependencies` 只管理 `sparkzxl-gateway-plugin-autoconfigure` 一条。

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `pom.xml`（根） | 修改 | 删除 `<module>sparkzxl-gateway-plugin</module>` |
| `sparkzxl-dependencies/pom.xml` | 修改 | 删除 `sparkzxl-gateway-plugin-autoconfigure` 条目（与 §3.1 同一文件） |
| `sparkzxl-gateway-plugin/`（2 个子模块） | **删除** | 整个目录删除 |

### 3.10 测试

| 文件 | 操作 | 说明 |
| --- | --- | --- |
| `sparkzxl-spi/src/test/.../ContextPropagationTest.java` | **新增** | 顺序（升序恢复 / 逆序清理）、失败隔离（一个 contributor 抛异常不影响其他）、snapshot 不可变 |
| `sparkzxl-spi/src/test/.../RpcContextPropagationTest.java` | **新增** | `serializeAll()` 合并顺序、`deserialize()` 恢复、失败隔离 |
| `sparkzxl-core/src/test/.../OtelTraceIdContextTest.java` | **新增** | 无 span → `null`；有 span → traceId/spanId；`fromSpan()` / `type()` 一致 |
| `sparkzxl-core/src/test/.../RequestLocalContextHolderTraceIdTest.java` | **新增** | 只读投影与 `TraceIdContext` 一致 |
| `sparkzxl-boot-starter/src/test/...` | 可选 | 装配与 `spring.trace.type` WARN；boot-starter 无测试基础设施，建议先以 core/spi 单测 + grep 门禁替代 |

### 3.11 文档与发布说明（另计，不计入 45 个代码文件）

| 文件 | 操作 | 改法 |
| --- | --- | --- |
| `docs/_sidebar.md` | 修改 | 移除 `Spring Cloud Skywalking链路追踪`（`forward/222`，文件已不存在）与 `链路追踪实战之SkyWalking环境搭建` 两条（D13） |
| `docs/README.md` | 修改 | 同上两处链接 |
| `RELEASE-NOTES.md`（仓库根） | **新增** | 第 1b 片前起草：`tid` 硬切、`spring.trace.type` 移除、`apm-toolkit-*` 消失、gateway plugin 退役、`traceId()` 由 `"N/A"` 改 `""`、`getTraceId()` 无值返回 `""`（D20/D26） |

## 4. 提交切片与编译原子性

**1b 内部不可拆分**：删 `TraceTypeEnum` 与改 `TraceProperties` / `TraceAutoConfig` 必须同片，否则编译失败。

| 片 | 内容 | 可独立编译 |
| --- | --- | --- |
| 0 | **退役** `sparkzxl-gateway-plugin`（根 pom module + BOM 条目 + 删目录） | ✅（独立，可单独提交） |
| 1a | **纯增量**：`opentelemetry-api`（dependencies/core，core 非 optional）；`sparkzxl-spi` 线程 + RPC 契约与传播器；core 默认 contributor（Mdc / RequestContext / OTel）+ 注册文件 + `OtelTraceIdContext`；工厂 Spring 查找（旧签名不变）；`ContextTaskDecorator` 改用 propagation；datasource contributor + 注册；**Dubbo / HTTP RPC contributor + 注册 + `RequestContextFilter` 委托**；boot `ThreadPoolAutoConfig` 删未使用 import | ✅（非 breaking，可先合） |
| 1b | **breaking**：`LOG_TRACE_ID` 改名；logback pattern / 布局 / `mdcFields`；删 `apm-toolkit-*`；删 SkyWalking / Local / `TraceTypeEnum`；`TraceAutoConfig` / `TraceProperties` / `BootContextFilter`；rpc / feign `asSupplier`；job `"N/A"`；文档与 `RELEASE-NOTES` | ✅（**需 G1 先完成 + 协调窗口**） |
| 2 | 测试 + grep 验收门 | ✅ |

**1a 内部顺序**：spi → core → datasource → boot（后者依赖前者的类）。

> **顺序硬约束**：`apollo-gateway` 的 `MDCFilter` 仍 import `TraceTypeEnum`，**必须先完成 §9 的网关修正（G1），再执行删除 `TraceTypeEnum` 的 1b 片**，否则网关编译失败。

> **分支策略（D23）**：新开 `feature-2.0.1-otel`；第 0 片与 1a 片先合回 `feature-2.0.1`，breaking 片（1b）留在分支，待 6 个消费方协调窗口合回。

> **时序风险**：`RequestLocalContextHolder.traceId()` 当前默认返回 `"N/A"`。「停止写入」（`BootContextFilter` 删除 `setTraceId`）与「改为只读投影」（`RequestLocalContextHolder` 委托 `TraceIdContext`）必须在**同一片**完成；拆开会出现中间状态——写入已停、读取仍读 holder，所有读取点拿到 `"N/A"` 且不报错。

## 5. 兼容性与迁移

### 5.1 Breaking 清单

| 项 | 影响 | 处理 |
| --- | --- | --- |
| 删 `TraceTypeEnum` / `SkywalkingTraceIdContext` / `LocalTraceIdContext` | **`apollo-gateway` 会编译失败**（import 该枚举；`apollo-gateway-proxy` 已废弃，按废弃处理） | 先改 `apollo-gateway`（§9），再删枚举；release note 标注 |
| `spring.trace.type` 整体移除（含 `skywalking`/`otel`/`local`） | 配置被忽略并打 WARN；未挂 agent 时不再有 trace id | release note 提示「挂 agent 才有 trace id」 |
| `apm-toolkit-*` 从依赖树消失 | 依赖传递获取 SkyWalking toolkit 的消费者编译/运行失败 | release note；生产 `apollo-gateway` 自管 9.5.0 不受影响（`apollo-gateway-server` 已出范围，D33） |
| `LOG_TRACE_ID` 由 `tid` → `trace_id`（硬切，无别名，D17） | 覆盖 `logging.console-pattern` 仍写 `%X{tid}` 的消费者日志拿不到 trace id | release note + `%X{trace_id}` 迁移示例 |
| 退役 `sparkzxl-gateway-plugin` | 依赖它的外部消费者编译失败 | release note；工作区无消费者 |
| `RequestLocalContextHolder.traceId()` 返回 `""`（原 `"N/A"`） | 依赖哨兵值的消费者判断逻辑变化 | release note；只读投影一版后删除 |
| `getTraceId()` 无值时返回 `""` | 原可能返回 `null` | 归一后更安全，无需迁移 |

### 5.2 消费方影响面

`sparkzxl-dependencies 2.0.1-SNAPSHOT` 被 6 个仓共享：`apollo-user-center`、`apollo-iam-server`、`apollo-workflow`、`apollo-gateway`、`apollo-api-docking`、`spark-data-protection`。工作区内**没有任何消费者设置 `spring.trace.type`**，实际风险主要来自工作区外的下游。

### 5.3 发布说明

第 1b 片前起草仓库根 `RELEASE-NOTES.md`，按版本列 breaking 与迁移项：

- `tid` 硬切：`%X{tid}` → `%X{trace_id}` 迁移示例；
- `spring.trace.type` 整体移除；
- `apm-toolkit-*` 从依赖树消失；
- `sparkzxl-gateway-plugin` 模块退役；
- `RequestLocalContextHolder.traceId()` 由 `"N/A"` 改为 `""`；
- `getTraceId()` 无值时返回 `""`。

由用户在协调窗口通知 6 个消费方（`apollo-user-center`、`apollo-iam-server`、`apollo-workflow`、`apollo-gateway`、`apollo-api-docking`、`spark-data-protection`）。

## 6. 验收门禁

```bash
# 1. 编译（JDK 8）
mvn -q -DskipTests install

# 2. 单测
mvn test -pl sparkzxl-spi,sparkzxl-core

# 3. 全仓 grep 验收门（全部应为 0）
rg -n "apm-toolkit|org\.apache\.skywalking" --glob '!**/target/**' .
rg -n "TraceTypeEnum|SkywalkingTraceIdContext|LocalTraceIdContext" --glob '!**/target/**' .
rg -n "%X\{tid\}|tid</mdcFields>|ConditionalTraceLayout|LocalMDCPatternConverter" --glob '!**/target/**' .
rg -n "ConsumerWrapper|SupplierWrapper" --glob '!**/target/**' .
rg -n "TransmittableThreadLocalMdcAdapter|MdcContextAdapterInitializer" --glob '!**/target/**' .
rg -n "sparkzxl-gateway-plugin" --glob '!**/target/**' .
rg -n "Skywalking链路追踪|链路追踪实战之SkyWalking" docs/_sidebar.md docs/README.md   # 应为 0
```

运行期验收（挂 agent `v2.34.0`，断言口径见 D25 / 部署文档 §11.5）：

- **Filter 阶段 `Span.current()` 实测**（D15/D19：本地分支加一行临时日志，结论留证后丢弃）——确认 span 在第一个 Filter 处已激活。
- 请求线程 / `@Async` / `CompletableFuture` / `@Scheduled` / XXL-Job 的 `trace_id` 实测结论。
- `RequestLocalContextHolder.traceId()` 只读投影与 `TraceIdContext` 一致。
- 任务结束后 MDC 无残留。

## 7. 回滚

- 代码：按片 revert；若已发布 SNAPSHOT，消费方可暂时锁定上一个构建产物。
- 行为：`spring.trace.enabled=false` 可关闭装配；日志键回退需整片 revert 1b（1b 含改名，不能只回退一部分）。
- 数据：本次不涉及数据迁移。

## 8. 未决项与后续

| 项 | 建议 | 影响 |
| --- | --- | --- |
| TTL | **已按 D31 退役为传播机制**（删适配器 / initializer / 注册 / 未用 import）；依赖保留给三个 holder | 三个 holder 迁出另开任务（需验证继承语义） |

## 9. 生产网关 traceId 修正（apollo-gateway，独立仓）

范围：仅 `work-apollo/apollo-gateway`（生产网关）。`apollo-gateway-proxy` 已废弃，不在范围（D39）。

### 9.1 现状问题（`MDCFilter`）

| # | 问题 | 位置 |
| --- | --- | --- |
| 1 | id 不是 W3C 格式：`LOCAL` → `UUID.snowflake`；`SKYWALKING` → segment 格式 | 生成分支 |
| 2 | 不注入 `traceparent`，只塞自定义 `traceId` 头 | `h.add(TRACE_ID_HEADER, ...)` |
| 3 | 不尊重入站 trace：`h.add` 不检查入站，已有 `traceId` 时产生重复头；入站 `traceparent` 被忽略 | 同上 |
| 4 | 响应式 MDC 串号：`doFinally(MDC.clear())` 在共享 event-loop 线程上执行，可能清掉另一个在途请求的 MDC | `doFinally` |
| 5 | 耦合 `TraceTypeEnum`，阻塞框架清理 | import |
| 6 | 为 fallback 引入 `apm-toolkit-webflux` 9.5.0 | pom |

### 9.2 修正设计

| 项 | 改法 |
| --- | --- |
| 挂 agent | 与 `spark-iam-server` 同标准（init-container / 卷 + `JAVA_TOOL_OPTIONS` + `OTEL_*`）；Spring Cloud Gateway 2.x 在 agent 支持列表（`http.route` span） |
| id 来源 | `MDCFilter` 不再生成 id，读 `Span.current()`；`opentelemetry-api` 经 `sparkzxl-core` 传递获得（core 非 optional），网关**无需新增依赖** |
| 入站 | 有 `traceparent` → agent 提取并续上；无 → 网关新建 trace |
| 下游 | `traceparent` 由 agent 注入；legacy `traceId` 头保留，值等于 OTel trace id（D37） |
| 入站 legacy | 入站 `traceId`（非 W3C）→ 存 `upstream_trace_id`（仅关联） |
| 响应式 MDC | 按信号写入 + 按 key 清理，去掉全局 `MDC.clear()`；沿用 `GatewayPluginAutoConfig` 的 subscriber 模式 |
| 依赖 | 删 `apm-toolkit-webflux` 与 `WebFluxSkyWalkingTraceContext` |
| 配置 | 网关自有 `TraceProperties` 删 `type`，保留 `enabled` |
| 其他 | `GlobalExceptionJsonHandlerConfig` 去掉 `RequestLocalContextHolder.setTraceId`（D3） |

### 9.3 切片与顺序

| 片 | 内容 | 前置 |
| --- | --- | --- |
| G1 | 改 `MDCFilter` / `TraceProperties` / `GlobalExceptionJsonHandlerConfig`，删 SkyWalking toolkit（`opentelemetry-api` 经 core 传递，无需新增） | 无 |
| G2 | 网关挂 agent（部署）+ 验证 | G1 |
| 1b | 框架删 `TraceTypeEnum` | **G1 完成** |

### 9.4 网关 trace 丢失（待分析：线程切换）

用户报告：`apollo-gateway` 存在链路丢失，怀疑「线程不是同一个」。代码事实：

- `MDCFilter` 在 **filter 线程**（Netty event-loop / gateway handler）`MDC.put`；
- `doOnEach` 从 **Reactor Context** 重放 MDC（只在有信号时生效）；
- `doFinally(MDC.clear())` 在**完成线程**执行。

三个待验证假设：

| # | 假设 | 机制 | 区分方法 |
| --- | --- | --- | --- |
| H1 | 线程切换导致 MDC 为空 | Reactor `publishOn` / `flatMap` 切线程后 ThreadLocal 丢失；信号之间的日志没有 MDC | 打线程名 + MDC trace_id：若为空且线程名变了 → H1 |
| H2 | `doFinally(MDC.clear())` 清错线程 | 完成线程可能是另一个在途请求正在用的 event-loop 线程 → 清掉别人的 MDC（串号） | 并发两个请求，观察 trace_id 是否互相串 |
| H3 | id 本身不连续 | 网关自造 / SkyWalking id，下游 OTel 新建 trace → 两套 id | 对比网关日志 id 与下游 `traceparent`：不同 → H3（不是线程问题） |

验证方法：在 filter 入口、`publishOn` 前后、controller 各打一行日志（线程名 + MDC `trace_id` + `Span.current()` 是否有效），对比下游收到的 `traceparent`。

G1 的修正预期：agent 提供 Reactor Context 传播与 `Span.current()`；MDC 改为**按信号写入、按 key 清理**，去掉全局 `clear()` → H1/H2 消除；H3 由「同一 32-hex trace id」解决。状态：**待分析**，不阻塞 G1；G1 实施时按上面方法复现并留证。

### 9.5 验证

| 场景 | 断言 |
| --- | --- |
| 网关日志 `trace_id` | 与下游服务 `trace_id` 相同（同一 trace） |
| 下游服务 | 收到 `traceparent`，span 续上 |
| 非 OTel 下游 | 仍收到 `traceId`，值等于 `trace_id` |
| 并发请求 | MDC 不串号（两个并发请求各自 `trace_id` / `tenantId`） |
| 入站 legacy `traceId` | 存入 `upstream_trace_id`，不参与 trace 判定 |

## 10. phoenix-framework 对齐（下游服务）

事实：`apollo-gateway` 的下游业务服务依赖 `phoenix-framework`，而 phoenix 有与 sparkzxl **同构**的 SkyWalking/`tid` 设计：

| 能力 | phoenix 位置 |
| --- | --- |
| `TraceTypeEnum` / `SkywalkingTraceIdContext` / `LocalTraceIdContext` | `phoenix-core` |
| `TraceAutoConfig` / `TraceProperties` / `MdcFilter` | `phoenix-boot-starter` |
| `LOG_TRACE_ID = "tid"` | `phoenix-annotation` |
| `%X{tid}` pattern / `mdcFields` / `ConditionalTraceLayout` / `LocalMDCPatternConverter` | `phoenix-log-starter` |
| `ConsumerWrapper` / `SupplierWrapper` | `phoenix-log-starter` / `phoenix-feign-resilience4j-starter` |
| `apm-toolkit-*` | `phoenix-dependencies` / `phoenix-core` / `phoenix-log-starter` |

关键结论：**挂 agent 就有 span，但日志关联必须改 phoenix** —— `MdcFilter` 仍把本地/SkyWalking 的假 id 写进 `tid`，pattern 也是 `%X{tid}`，`mdcFields` 同样是 `tid`。不改 phoenix，下游日志与 trace 永远对不上。

| 阶段 | 内容 | 性质 |
| --- | --- | --- |
| P0 | phoenix 服务挂 agent（部署） | 有 span，日志仍是假 id |
| P1（最小日志修正） | `MdcFilter` 读 `Span.current()`；pattern `%X{tid}` → `%X{trace_id}`；`mdcFields` 改 `tenantId,trace_id`；停止写假 `tid` | 日志与 trace 关联，改动小 |
| P2（完整对齐） | 删 SkyWalking / 枚举 / TTL MDC 适配器 / `ConsumerWrapper` / `SupplierWrapper`；加 contributor 机制（spi 契约 + core 默认 contributor）；`traceId()` 只读投影；`upstream_trace_id` | 与 sparkzxl 同构的镜像改造 |

约束：phoenix 是**独立仓、独立发布线**，建议**单独立项**；本方案只定义契约（`trace_id` 键、`traceparent`、`upstream_trace_id`）与 P1/P2 的最小内容。**P1 的逐文件清单已单独出**：`work-framework/phoenix-framework/docs/plan/otel-p1-log-correlation-checklist-20261126.md`（10 个文件，含 `MdcFilter` 改法与验证）。P1 是「日志可关联」的前置，P0 是「有 trace」的前置。

## 11. SLS 字段迁移（`mdcFields`）

事实：`AliYunLogAppender` 继承 `LoghubAppender`（`aliyun-log-logback-appender` 0.1.19），`<mdcFields>` 是它的属性，把指定 MDC 键提升为 **SLS 可查询字段**；而 appender 的 `<pattern>` 里**不含** trace id。所以 **SLS 链路查询完全依赖 `mdcFields`**。

| 项 | 内容 |
| --- | --- |
| 现状 | `<mdcFields>tenantId,tid</mdcFields>`（sparkzxl 与 phoenix 各一处） |
| 目标 | `<mdcFields>tenantId,trace_id</mdcFields>` |
| 代码改动 | 仅 XML，无 Java 改动（属性继承自 `LoghubAppender`） |

迁移步骤（必须同窗口完成，`tid` 不再写入 MDC，无法灰度共存）：

1. 发布前在 SLS 侧为 `trace_id` 建好字段索引（若字段需显式开启）；
2. 更新 SLS 查询、仪表盘、告警中所有 `tid` 引用为 `trace_id`；
3. 同一窗口切换应用日志键与 SLS 查询；
4. 验证：用已知 `trace_id` 在 SLS 查到日志并与后端 trace 对上；确认 `tenantId` 字段仍在。

风险：查询未同步 → 链路查询**静默失效**（字段缺失，不报错）。

## 12. resilience4j 适配（线程切换）

**结论：`asSupplier` 已经做了 MDC + 业务上下文的跨线程传播，缺的只是 OTel Context；改用 `ContextPropagation` 后，三层捕获统一由 contributor 接管，手写代码删除。**

`FeignCircuitBreakerInvocationHandler.asSupplier(...)` 现状：

```java
final RequestContextHelper.ContextSnapshot snapshot = RequestContextHelper.capture();  // 业务上下文
final Map<String, String> mdcContextMap = MDC.getCopyOfContextMap();                   // MDC
final Thread caller = Thread.currentThread();
return () -> {
    boolean isAsync = caller != Thread.currentThread();
    if (isAsync) { RequestContextHelper.restore(snapshot); MDC.setContextMap(mdcContextMap); }
    ...
    finally { if (isAsync) { RequestContextHelper.reset(); MDC.clear(); } }
};
```

所以：

| 层 | 现状 | 本次改动 |
| --- | --- | --- |
| 业务上下文 | ✅ 已传播（`RequestContextHelper.capture/restore`） | 不动 |
| MDC | ✅ 已传播（`getCopyOfContextMap` / `setContextMap`） | 不动 |
| **OTel Context** | ❌ **没有**（原来靠 SkyWalking 的 `SupplierWrapper`） | 在 `asSupplier` 里补 |

改法（改用 `ContextPropagation`，与 §3.6 一致；不再手写三层捕获）：

```java
final ContextSnapshot snapshot = ContextPropagation.captureAll();   // OTel + MDC + 业务，一次捕获
return () -> {
    try (ContextScope scope = ContextPropagation.open(snapshot)) {     // 升序恢复
        return dispatch.get(method).invoke(args);
    }                                                              // 逆序清理
};
```

依赖：`sparkzxl-core` 的 `opentelemetry-api` 已改为**非 optional**（D41），`sparkzxl-feign-resilience4j-starter` **无需再声明** OTel 依赖。

为什么不能只靠 agent：resilience4j 的 `ThreadPoolBulkhead` / `Timelimiter` / `CompletableFuture` 路径不保证被 agent 的 executor 埋点覆盖；`asSupplier` 的显式捕获/恢复是**确定行为**，与 agent 覆盖与否无关。

fallback：当前 fallback lambda **没有**任何上下文传播（现状缺口）。用同一份 `snapshot` + `ContextPropagation.wrapFunction(...)` 包装；是否本轮做由你定（成本与 supplier 相同）。

验证：

| 场景 | 断言 |
| --- | --- |
| Feign + CircuitBreaker（同步路径） | 上下文不丢（回归） |
| Feign + `ThreadPoolBulkhead`（强制换线程） | 子线程内 `Span.current()`、MDC `trace_id`、业务上下文都在 |
| fallback 执行 | 上下文同样在（若本轮包装） |

## 13. 上下文管理机制（已采纳：D40–D42）

流程图：[context-propagation-registry-20261126](diagrams/context-propagation-registry-20261126.drawio)（[PNG](diagrams/context-propagation-registry-20261126.png) / [SVG](diagrams/context-propagation-registry-20261126.svg)）。

### 13.1 现状问题（三套实现，覆盖不一致）

| 位置 | 传播的上下文 | 缺什么 |
| --- | --- | --- |
| `ContextTaskDecorator` | `RequestContextHelper.capture()` + MDC + tenantId + `DynamicDataSourceContextHolder`（反射） | OTel |
| `asSupplier`（Feign/resilience4j） | `RequestContextHelper.capture()` + MDC | **数据源、OTel** |
| `SupplierWrapper`（SkyWalking） | SkyWalking 上下文 | 其他全部 |

即：**Feign 异步路径会丢租户数据源上下文**——现有不一致，不是未来风险。

### 13.2 设计

```java
@SPI
public interface ContextContributor {
    int order();                                   // 恢复顺序；OTel 最小（最外层）
    ContextSnapshot.Part capture();               // 提交线程
    ContextScope restore(ContextSnapshot.Part part); // 执行线程；返回需关闭的作用域
}
// ContextSnapshot / ContextScope 为顶层类（非嵌套），见 §3.2

public final class ContextPropagation {
    public static ContextSnapshot captureAll() { ... }
    public static ContextScope open(ContextSnapshot snapshot) { ... }   // try-with-resources
    public static <T> Supplier<T> wrap(Supplier<T> s) { ... }
    public static Runnable wrap(Runnable r) { ... }
    public static <T> Callable<T> wrap(Callable<T> c) { ... }
}
```

内置 contributor（`@SPI` / `@Join` + `ExtensionLoader.getJoins()`，注册文件为 `META-INF/<接口全限定名>`，Dubbo 风格 properties）：

| contributor | 捕获 | 恢复 | order |
| --- | --- | --- | --- |
| `OtelContextContributor` | `Context.current()` | `makeCurrent()` → Scope | -100 |
| `MdcContextContributor` | `MDC.getCopyOfContextMap()` | `setContextMap` | 0 |
| `RequestContextContributor` | `RequestContextHelper.capture()` | `restore` | 10 |
| `DataSourceContextContributor` | `DynamicDataSourceContextHolder`（缓存 MethodHandle） | push / clear | 100 |

规则：

1. `capture()` 便宜且不抛异常；失败 → 空 snapshot + WARN，不影响其他。
2. `restore()` / `cleanup()` 相互隔离；升序恢复、**逆序清理**（OTel 最先开、最后关）。
3. **任何 contributor 不得全局 `MDC.clear()`**，只清自己的键。
4. snapshot 不可变；`open()` 返回 `ContextScope`，配 try-with-resources。

### 13.3 替换关系

| 现在 | 之后 |
| --- | --- |
| `ContextTaskDecorator` 手写 MDC / tenant / 反射 | `captureAll()` + `open(snapshot)` |
| `asSupplier` 手写 MDC + `SupplierWrapper` | 同上（OTel 自动包含） |
| `RequestContextHelper.wrapRunnable/wrapCallable` | 委托 `ContextPropagation` |
| 计划中的 `TracingContextTaskDecorator` | **不需要**（`OtelContextContributor` 覆盖） |

### 13.4 迁移路径

| 阶段 | 内容 |
| --- | --- |
| A | `sparkzxl-spi`：`ContextContributor` + `ContextSnapshot` + `ContextScope` + `ContextPropagation`；`core`：MDC / RequestContext / OTel 三个默认 contributor + 注册文件；迁 `asSupplier` 与 `ContextTaskDecorator`；旧 API 标 deprecated 委托 |
| B | `DataSourceContextContributor`（datasource starter 注册），把反射从 core 移出 |
| C | RPC 跨进程 contributor（Dubbo attachments / HTTP headers）——另一层序列化语义，phase 2 |

### 13.5 权衡

| 收益 | 代价 |
| --- | --- |
| 一个 API 收敛所有跳转点；修掉现有不一致 | 多一层抽象；每个模块要写 `META-INF/<接口FQN>` 注册文件 |
| 新增上下文零改动跳转点 | 每跳 capture 全部 contributor，需保持便宜 |
| 顺序与清理有显式契约 | 顺序错误会影响 OTel scope，需要单测保证 |

### 13.6 已定（Q40–Q44）

| # | 问题 | 决定 |
| --- | --- | --- |
| Q40 | 是否采纳该机制 | **是**（修掉 Feign 异步丢租户数据源的现有不一致） |
| Q41 | 注册机制 | **`sparkzxl-spi`**（`@SPI` / `@Join` / `ExtensionLoader.getJoins()`），不用裸 ServiceLoader |
| Q42 | 本轮是否同时迁 datasource | **是**（`DataSourceContextContributor` 放 datasource starter，反射移出 core） |
| Q43 | 是否用 `OtelContextContributor` 取代 `TracingContextTaskDecorator` | **是**（D42，删掉该类） |
| Q44 | RPC 跨进程是否纳入 contributor | **是（Q46a）**：Dubbo + HTTP 都做，见 §13.8 |

### 13.7 模块边界与注册管理

| 内容 | 所在模块 | 依赖 | 边界理由 |
| --- | --- | --- | --- |
| `ContextContributor` / `ContextSnapshot` / `ContextScope` / `ContextPropagation` | **`sparkzxl-spi`** | slf4j + commons-lang3（已有） | 契约与加载机制属于扩展层，不依赖任何业务模块 |
| `MdcContextContributor` | `sparkzxl-core` | slf4j（core 已在用） | 无外部依赖，默认 contributor |
| `RequestContextContributor` | `sparkzxl-core` | `RequestContextHelper`（core） | 同上 |
| `OtelContextContributor` | **`sparkzxl-core`** | `opentelemetry-api`（core 非 optional） | D41：OTel 是核心能力，不再放 boot-starter |
| `DataSourceContextContributor` | `sparkzxl-datasource-starter` | `dynamic-datasource-spring-boot-starter`（该模块已有） | 谁拥有 `DynamicDataSourceContextHolder` 谁注册 |
| `RpcContextContributor` / `RpcContextPropagation` | **`sparkzxl-spi`** | slf4j + commons-lang3 | RPC 契约与加载机制同属扩展层 |
| `DubboRpcContextContributor` | `sparkzxl-dubbo-starter` | Dubbo（已有） | 谁拥有 Dubbo attachment 谁注册 |
| `HttpRpcContextContributor` | `sparkzxl-distributed-cloud-starter` | Spring Web（已有） | 谁拥有 HTTP header 谁注册 |
| 未来：Security / XxlJob / 租户数据源 | 各自 starter | 各自依赖 | 同一原则：谁拥有上下文谁注册 |

依赖方向：`core → spi`（已有），`datasource → core`，`feign → core`；**spi 不依赖任何业务模块，core 不依赖 datasource-starter 等贡献方模块**（contributor 由各模块自己注册，core 只提供默认三个）。

注册方式：每个模块自己提供 `META-INF/com.github.sparkzxl.spi.context.ContextContributor`（`@SPI` 接口全限定名，Dubbo 风格 properties）：

```
# sparkzxl-core/src/main/resources/META-INF/com.github.sparkzxl.spi.context.ContextContributor
mdc=com.github.sparkzxl.core.context.MdcContextContributor
request=com.github.sparkzxl.core.context.RequestContextContributor
otel=com.github.sparkzxl.core.context.OtelContextContributor

# sparkzxl-datasource-starter/src/main/resources/META-INF/com.github.sparkzxl.spi.context.ContextContributor
dataSource=com.github.sparkzxl.datasource.context.DataSourceContextContributor
```

管理规则：

| 规则 | 做法 |
| --- | --- |
| 依赖方向 | 贡献方模块（如 datasource-starter）→ core（SPI）；**core 不得反向依赖贡献方模块**；用 ArchUnit 守卫（core 已有 ArchUnit 测试） |
| 顺序区段 | `-1000..-1` 跨切面（OTel `-100`）；`0..99` 框架（MDC `0`、RequestContext `10`）；`100+` 基础设施（DataSource） |
| 条件激活 | `ExtensionLoader` 加载是静态的；条件逻辑放 contributor 内部（未激活时 `capture()` 返回空快照），不用 Spring 条件装配 |
| 失败隔离 | `ExtensionLoader.getExtensionClasses()` 后逐个实例化并 try/catch，避免一个 contributor 初始化失败拖垮全部 |
| 可见性 | 启动时打印注册结果（名称 + order + 来源模块）；actuator 端点可后续加 |
| 打包 | Spring Boot repackage 保留 `META-INF/<接口FQN>` 资源文件；若用 shade，需要 `META-INF` 合并 transformer |
| 兼容 | SPI 为内部契约：新增 contributor 非破坏；改 `order` 语义是破坏，需 release note |
| 测试 | 每个 contributor 模块自带 capture/restore/cleanup 单测；spi 一条顺序与隔离测试（一个 contributor 抛异常不影响其他） |

为什么不用 Spring beans 或静态注册：Spring beans 需要让 registry 依赖 Spring（非 Spring 场景不可用）；静态 `register(...)` 时序难控、易重复。`sparkzxl-spi` 的 `ExtensionLoader` 零业务依赖、启动即固定、按模块自治，且 core 已经在依赖它。

### 13.8 RPC 跨进程 contributor（Q44 / Q46a）

与线程级 `ContextContributor` **分开接口**，避免线程 contributor 被迫实现 RPC：

```java
@SPI
public interface RpcContextContributor {
    int order();
    Map<String, String> serialize();                 // 出站：当前上下文 → header/attachment
    void deserialize(Map<String, String> payload);   // 入站：header/attachment → 当前上下文
}
```

| 实现 | 宿主 | 职责 |
| --- | --- | --- |
| `DubboRpcContextContributor` | `RequestContextFilter`（保留为宿主） | 业务键 → attachment `request-local-context`；provider 端反序列化 |
| `HttpRpcContextContributor` | `RestTemplateHeaderInterceptor` / `FeignHeaderRequestInterceptor` | 业务键 → HTTP header；客户端侧 `deserialize` 空实现 |

边界：**trace 不走 RPC contributor** —— agent 负责 `traceparent`（Dubbo attachments / HTTP headers）；RPC contributor 只搬业务上下文。顺序只用于序列化合并，不参与线程 restore。

注册：`META-INF/com.github.sparkzxl.spi.context.RpcContextContributor`，Dubbo / cloud 各自注册。
