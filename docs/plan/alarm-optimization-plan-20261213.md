# sparkzxl-alarm 优化实施方案

> 状态：已实施 ｜ 日期：2026-12-13 ｜ 基线：`release-20261130` @ `9911e23c` ｜ 版本线：`2.0.1-SNAPSHOT`
> 结论来源：sparkzxl-alarm 全模块源码评审（2026-12-13）+ phoenix-alarm 支线对照审计（2026-12-13）
> 支线评估结论见 [附录 A](#附录-aphoenix-framework-对照评估结论)，phoenix 实施方案独立维护于
> `work-framework/phoenix-framework/docs/plan/alarm-optimization-plan-20261213.md`

---

## 1. 背景与范围

### 1.1 背景

对 `sparkzxl-alarm`（core / starter / dingtalk / wetalk / feishutalk 五个子模块）完成全量源码评审，
确认 8 项 P0 正确性/可靠性缺陷与 4 项 P1 风险。模块自 2022 年引入后无系统性缺陷清理，全模块零测试。

### 1.2 范围边界（重要，已裁决）

**明确不动：**

- `variables` 变量与 `#{[key]}` SpEL 模板渲染链路。该语法是横跨硬编码模板、Nacos 配置、JSON 模板文件的
  既定公共契约，变量由开发人员定义，本次不做任何改动（含缺 key 渲染表现）。
- `@Alarm` 注解 AOP「成功也发送（state=✅）」的发送时机语义——只修异常契约与发送隔离。
- `AopUtil.parseExpression`（expressionJson 参数提取）保持 `StandardEvaluationContext`。

**本次修复：** P0 全部 8 项 + P1 四项（负载均衡溢出、凭证日志脱敏、序列化器统一、异常处理器开关化）。

**后续项（本期不做，见第 7 节）：** 配置开关编排重构、重试/限流/聚合能力建设、全部 P2 项。

### 1.3 下游使用面（已核实，2026-12-13）

| 事实 | 影响 |
|------|------|
| `AlarmClient` 直调仅 5 处：SQL 告警（apollo-user-center/oauth-server、spark-iam-server/authorization-server）+ 网关上下线通知（apollo-gateway-server、apollo-gateway、apollo-gateway-proxy），全部 wetalk+dingtalk 两通道 | 行为变更回归面收敛在这 5 处 |
| `AlarmConstant`、`AlarmException`、`AlarmExceptionHandler`、`AsyncCallException`、`RandomAlarmLoadBalancer` 下游**零引用** | 内部 API 改名与签名调整无编译破坏 |
| `@Alarm` 注解 AOP + 模板体系（alarm-starter 整个模块）下游**零使用** | starter 模块修复完全自由；注意 work-apollo 四仓出现的 `org.phoenix.alarm.*` 是 phoenix-framework 体系，与本模块无关 |
| 下游 pom 只依赖 `alarm-wetalk-starter` + `alarm-dingtalk-starter`（无 feishutalk） | feishutalk 修复不阻塞下游 |

---

## 2. 问题清单

### P0（正确性 / 可靠性）

| # | 缺陷 | 位置 | 影响 |
|---|------|------|------|
| P0-1 | 双 `AlarmConstant` 同 FQN 冲突（core 为 interface、starter 为 class，同包同名） | `sparkzxl-alarm-core/.../constant/AlarmConstant.java`、`sparkzxl-alarm-starter/.../constant/AlarmConstant.java` | fat jar 类遮蔽，加载顺序不利时 `NoSuchFieldError` 直接炸掉告警装配 |
| P0-2 | AOP 拦截器 `catch (Throwable e) { throw new Throwable(e); }` 抹掉业务异常类型 | `sparkzxl-alarm-starter/.../aop/AlarmAnnotationInterceptor.java:76` | `@Alarm` 方法抛出的业务异常无法被调用方按原类型捕获 |
| P0-3 | `finally` 中发送告警无异常隔离；`getVariablesHandler` 在 `proceed` 之前取 bean 失败直接中断业务 | 同文件 :57、:78-87 | 告警侧任何故障（模板缺失、bean 缺失、发送异常）都会替换/阻断业务异常与返回 |
| P0-4 | `getAlarmConfig`：`enabled=false` 跳过校验后 `alarms.get()` 返回 null → NPE；渠道未配置时误用 ALARM_DISABLED 错误码 | `sparkzxl-alarm-core/.../executor/AbstractAlarmExecutor.java:112-116` | 总开关关闭时所有发送调用 NPE |
| P0-5 | 假异步：`isAsync()` 分支 `supplyAsync` 后立即 `get()` 阻塞；异步分支 `catch (HttpException)` 后仍返回 `success` | 三个渠道 executor 的 `sendAlarm`（如 `DingTalkAlarmExecutor.java:49-62`） | async=true 比同步更差（额外线程切换+线程池占用），且失败谎报成功、告警静默丢失 |
| P0-6 | HTTP 请求无超时（hutool 默认无限）+ `future.get()` 无超时 | 同上三处 | IM API 挂死永久占住调用/工作线程，线程池（默认队列 10 + AbortPolicy）耗尽后全部告警被拒 |
| P0-7 | `WeNews.transfer` 的 `break` 缩进错位在 `if (value instanceof List)` 之外 | `sparkzxl-alarm-wetalk-starter/.../entity/WeNews.java:53` | variables 首个变量非 List 时图文恒空，企微必报错且无提示 |
| P0-8 | JDBC 模板通道空壳：`new JdbcAlarmTemplateProvider((templateId) -> null)` | `sparkzxl-alarm-starter/.../autoconfigure/AlarmAutoConfiguration.java:52` | 配置 `channel=jdbc` 后每次模板查询必抛 TEMPLATE_NOT_FOUND |

### P1（可靠性 / 契约 / 安全）

| # | 缺陷 | 位置 | 影响 |
|---|------|------|------|
| P1-9 | `RandomAlarmLoadBalancer` 名为随机实为轮询；`Math.abs(index.getAndAdd(1) % size)` 溢出后取负 → 越界 | `sparkzxl-alarm-core/.../loadbalancer/RandomAlarmLoadBalancer.java:25,38` | 2^31 次调用后 `IndexOutOfBoundsException`；命名误导 |
| P1-10 | debug 日志输出完整 webhook（含 access_token/key）与报文；`AbstractAlarmExecutor` 另单独打 tokenId | 三个 executor + `AbstractAlarmExecutor.java:85` | debug 误开即凭证泄露 |
| P1-11 | 钉钉/企微用 hutool `JSONUtil.toJsonStr`（不识别 Jackson 注解，`alarmChannel` 泄漏进请求体），飞书却走 `JsonUtils`（Jackson） | 三个 executor | 报文契约依赖「哪个库恰好认哪个注解」；`@JsonIgnore` 对两通道形同虚设 |
| P1-12 | `AlarmExceptionHandler`（`@RestControllerAdvice`，仅处理 `AlarmException`/`AsyncCallException` 自有类型）随 core 装配无条件 `@Import`，无独立关闭开关 | `AlarmAutoConfig.java` | 与业务异常处理器无类型竞争；问题是「无条件且无逃生门」——若下游 advice 顺序确需调整时无法关闭 |

---

## 3. 修复方案设计

### 3.1 P0-1：starter 版常量类改名

- 现状：两个同 FQN `AlarmConstant`（core=interface 装配/配置常量；starter=class AOP 模板常量）。
- 方案：starter 版整体改名 `AlarmTemplateConstant`（内容原样保留），包名同步调整为
  `com.github.sparkzxl.alarm.template.AlarmTemplateConstant`；core 版不动；`AlarmAnnotationInterceptor`
  等引用方同步更新 import。
- 兼容性：下游零引用（已核实），无编译破坏。

### 3.2 P0-2：异常契约修复

- 方案：`AlarmAnnotationInterceptor.invoke` 的 catch 块改为 `throw e;`（方法签名 `throws Throwable` 允许直接重抛），
  删除 `throw new Throwable(e)` 包装。
- 兼容性：恢复异常类型传播，属缺陷修复；下游 `@Alarm` 零使用，无回归面。

### 3.3 P0-3：发送隔离

- 方案：
  1. `getVariablesHandler`（Spring 取 bean + 断言）保持在 `proceed` 之前，但其异常改为捕获后
     `log.error` 并放行业务方法（变量处理器缺失不应阻断业务，告警内容退化为无变量模板）。
  2. `finally` 中 `alarmClient.send(...)` / `designatedRobotSend(...)` 整体包 try-catch，
     失败降级为 `log.error("alarm send failed, templateId={}", templateId, ex)`，确保任何告警侧故障
     都不影响业务异常传播与返回值。
- 兼容性：纯增强；「成功也发」语义保持不变。

### 3.4 P0-4：getAlarmConfig 条件修正 + 错误码拆分

- 方案：
  ```java
  Map<AlarmChannel, AlarmChannelConfig> alarms = alarmProperties.getChannel();
  if (!alarmProperties.isEnabled()) {
      throw new AlarmException(AlarmErrorEnum.ALARM_DISABLED);          // 总开关关闭 → 明确拒绝
  }
  AlarmChannelConfig alarmTypeConfig = alarms.get(alarmChannel);
  if (alarmTypeConfig == null) {
      throw new AlarmException(AlarmErrorEnum.CHANNEL_NOT_CONFIGURED);  // 新增错误码 D206「未配置告警渠道[{0}]」
  }
  AlarmConfig alarmConfig = function.apply(alarmTypeConfig.getConfigs());
  if (ObjectUtils.isEmpty(alarmConfig)) {
      throw new AlarmException(AlarmErrorEnum.CONFIG_NOT_FIND);
  }
  return alarmConfig;
  ```
- 兼容性：`enabled=false` 行为从 NPE 变为明确异常——下游调用点（5 处 `AlarmClient` 直调）均在
  try-catch 或监控线程异常兜底内，无破坏。

### 3.5 P0-5：真异步改造

- 现状：`supplyAsync(...)` 后立刻 `get()`；异步分支失败仍返回 success。
- 方案（三个 executor 统一）：
  ```java
  if (alarmConfig.isAsync()) {
      CompletableFuture.runAsync(() -> doSend(webhook, json, alarmId, message), alarmThreadPoolExecutor);
      // 受理即返回：SUCCESS 表示「已受理」，最终结果经 AlarmAsyncCallback / AlarmExceptionCallback 通报
      return AlarmResponse.success(alarmId, alarmId);
  }
  ```
  `doSend` 内部：成功 → `alarmAsyncCallback.execute(alarmId, body)`；任何异常 → `exceptionCallback(...)`。
  删除 `future.get()`。`doSend` 的异常 catch 从 `HttpException` 放宽为 `Exception`，与同步分支一致。
- 语义变化：async=true 时返回值从「发送完成」变为「已受理」。`AlarmAsyncCallback` /
  `AlarmExceptionCallback` 下游零引用，回调语义调整无破坏；RELEASE-NOTES 标注行为变更。

### 3.6 P0-6：HTTP 与 future 超时

- 方案：`AlarmProperties` 新增两个字段（默认 3000 / 5000）：
  ```java
  /** HTTP 连接超时(ms)，默认 3000 */
  private int httpConnectTimeoutMs = 3000;
  /** HTTP 读超时(ms)，默认 5000 */
  private int httpReadTimeoutMs = 5000;
  ```
  三个 executor 的 `HttpRequest.post(url)` 统一接
  `.setConnectionTimeout(props.getHttpConnectTimeoutMs()).setReadTimeout(props.getHttpReadTimeoutMs())`。
  全局配置（`spring.alarm.http-connect-timeout-ms` / `spring.alarm.http-read-timeout-ms`），不做 per-robot 粒度。
- 兼容性：新增配置默认值即生效；无既有配置可冲突。

### 3.7 P0-7：WeNews.transfer break 移位

- 方案：`break;` 移入 `if (value instanceof List)` 块末尾（对齐 `DingFeedCard.transfer` 的正确写法）。一行修复。
- 兼容性：图文消息当前下游零使用，纯缺陷修复。

### 3.8 P0-8：JDBC 空壳通道移除

- 方案：删除 `AlarmAutoConfiguration` 的 jdbc 分支 `@Bean`、`JdbcAlarmTemplateProvider` 类、
  `TemplateChannel.JDBC` 枚举项。保留 yaml / file 两通道。
- 兼容性：下游无 `channel=jdbc` 配置（模板体系整体零使用）；若未来需要 JDBC 模板，届时带真实
  JdbcTemplate 实现重新立项。

### 3.9 P1-9：负载均衡修正

- 方案：类改名 `RandomAlarmLoadBalancer` → `RoundRobinAlarmLoadBalancer`（bean 仍按
  `AlarmLoadBalancer` 接口注册，`@ConditionalOnMissingBean` 不受影响），取模改
  `Math.floorMod(index.getAndAdd(1), alarmConfigList.size())`。
- 兼容性：类名下游零引用；轮询语义不变。

### 3.10 P1-10：凭证日志脱敏

- 方案：新增 `AlarmUtils.maskTokenId(String tokenId)`（保留前 6 位 + `***`，null/短串安全处理）；
  三个 executor 的 debug 日志改打脱敏 webhook + 报文长度（`json.length()`）而非报文全文；
  `AbstractAlarmExecutor` 两处 tokenId debug 日志同步脱敏。
- 兼容性：日志行为变更，无 API 影响。

### 3.11 P1-11：序列化器统一

- 方案：钉钉/企微 executor 的 `JSONUtil.toJsonStr(message)` 换 `JsonUtils.getJson().toJson(message)`
  （Spring Boot classpath 必有 Jackson，`JsonUtils` 探测顺序保证行为确定）。
- 验证点（实施时核对）：
  - `Message.At.getIsAtAll()` → Jackson 属性名 `isAtAll`（钉钉 API 契约不变）
  - `WeText.Text.getMentioned_list()/getMentioned_mobile_list()` → `mentioned_list`/`mentioned_mobile_list`（企微契约不变）
  - `MsgType.alarmChannel` 的 `@JsonIgnore` 开始生效，报文不再带 `alarmChannel` 脏字段
  - 钉钉/企微官方对未知字段本就忽略，报文收紧只会更干净
- 兼容性：报文字段收窄；发送结果由 IM 平台确认，下游 5 处调用点发回归测试消息验证。

### 3.12 P1-12：异常处理器补独立关闭开关

- 定性复核（2026-12-13 修正）：该处理器只声明 `AlarmException`/`AsyncCallException` 两种
  `@ExceptionHandler`，对业务异常零干预；R 响应格式与 sparkzxl 系下游同源，无格式冲突。
  它是「漏到 Web 层的告警异常」的兜底格式化（下游 5 处实际调用点均在监控线程/`SmartLifecycle`/
  AOP 上下文，本就不经 Web 层），**默认注册是合理的**——引入告警功能即自带异常兜底。
- 方案：从 `AlarmAutoConfig` 移除 `@Import(AlarmExceptionHandler.class)`，新建独立配置类：
  ```java
  @ConditionalOnProperty(prefix = "spring.alarm.exception-handler", name = "enabled",
          havingValue = "true", matchIfMissing = true)
  @Import(AlarmExceptionHandler.class)
  public class AlarmExceptionHandlerAutoConfig { }
  ```
  并加入 core 的 `AutoConfiguration.imports`。默认**跟随 alarm 开关注册**（matchIfMissing=true），
  仅在个别应用 advice 顺序确需调整时以 `spring.alarm.exception-handler.enabled=false` 显式关闭。
- 兼容性：**无行为变更**（默认值与现状一致），仅补逃生门；不进 RELEASE-NOTES Breaking Changes。

---

## 4. 版本与分支策略

| 项 | 裁决 |
|----|------|
| 版本线 | 直接在 `2.0.1-SNAPSHOT` 上修改（BOM 以项目版本统一管理 alarm 全部子模块） |
| 分支 | 从 `release-20261130` 拉出 `feat-alarm-optimization`，下游编译验证通过后合回 |
| 提交批次 | ① core 缺陷修复（P0-4、P1-9/10/12 core 部分）；② starter 修复（P0-1/2/3/8）；③ 渠道 starter 修复（P0-5/6/7、P1-10/11 渠道部分）；④ 单测 + 文档 + RELEASE-NOTES |
| 配套任务 | `spark/apollo-gateway-server` 删除显式 `<sparkzxl-alarm.version>2.0.2-SNAPSHOT</sparkzxl-alarm.version>` 属性与依赖 `<version>` 标签，统一走 BOM（即 2.0.1-SNAPSHOT）；该仓无远端，本地单仓提交 |
| 版本记录 | `RELEASE-NOTES.md` 新增 `2.0.1-SNAPSHOT (alarm 优化)` 小节，沿用现有 Breaking Changes 格式：async=true 语义变为受理 |

---

## 5. 测试与验证计划

### 5.1 单元测试（junit-jupiter，参照 `sparkzxl-mybatis-starter` 既有先例）

| # | 用例 | 覆盖 |
|---|------|------|
| T1 | 轮询负载均衡分布正确；注入大 index（接近 `Integer.MAX_VALUE`）后取值不越界 | P1-9 |
| T2 | `getAlarmConfig` 三分支：enabled+配置存在 / enabled+渠道缺失（CHANNEL_NOT_CONFIGURED）/ disabled（ALARM_DISABLED） | P0-4 |
| T3 | `WeNews.transfer`：variables 首个 entry 为非 List 时图文仍正确填充 | P0-7 |
| T4 | `AlarmAnnotationInterceptor`：业务异常按原类型重抛；发送抛异常时业务异常仍原样传播；成功路径返回正常 | P0-2/3 |
| T5 | 异步发送：受理即返回；异步失败触发 `AlarmExceptionCallback`、不再产生假 success | P0-5 |
| T6 | `AlarmProperties` 超时字段默认值与配置绑定 | P0-6 |
| T7 | 钉钉报文序列化：不含 `alarmChannel` 字段；`at.isAtAll`/`mentioned_list` 字段名不变 | P1-11 |
| T8 | `maskTokenId`：常规/短串/null 输入 | P1-10 |

### 5.2 下游只读验证（不改任何下游代码）

- `mvn compile`：`work-apollo/apollo-user-center/oauth-server`、
  `spark/spark-iam-server/authorization-server`、`spark/apollo-gateway-server`（含版本属性修正后）。
- 行为冒烟（可选，下游仓自行安排）：SQL 告警、网关上下线通知各发一条真实消息。

---

## 6. 风险与回滚

| 风险 | 等级 | 缓解 |
|------|------|------|
| async=true 语义从「完成」变「受理」 | 中 | RELEASE-NOTES 标注；实施时 grep 下游 yaml 确认无 async=true 使用 |
| 序列化器切换后报文字段差异 | 低 | T7 单测 + 真实发送冒烟 |
| 改名/删除类引发下游编译错 | 低 | 下游零引用已核实 + 三仓编译验证 |

**回滚**：各提交独立可 `git revert`；SNAPSHOT 重发布即恢复。无数据、无配置迁移、无不可逆操作。

---

## 7. 后续项（本期明确不做）

1. **配置开关编排重构**：`spring.alarm.enabled`（无 matchIfMissing）× `channel.*.enabled` ×
   `template.enabled` 三层条件叠加语义混乱（core 未装配而 channel starter 开启 → 启动失败），需整体重设计。
2. **发送可靠性能力建设**：重试（指数退避）、平台限流适配（钉钉 20 条/分钟）、同源告警窗口聚合/抑制、
   失败兜底落盘。对 SQL 告警风暴场景（SlowSqlMonitorInterceptor 每条慢 SQL 一条消息）是真实痛点。
3. **P2 清单**：三个 executor `sendAlarm` 模板方法收敛；飞书 XStream 依赖移除（compile 作用域、
   硬编码 1.4.19、toXML 字符串拼接 NPE 风险）；`MessageFormat` 单引号吞噬（模板文本含英文单引号时内容损坏）；
   `MessageSubType.isSupport()` 死代码与支持矩阵数据驱动化；策略 `unionId()` 静态常量化；
   `FileAlarmTemplateProvider`（toMap 重复 key 抛异常、HashMap 非线程安全、http/https 冗余分支）；
   `AlarmThreadPoolProperties` 手写 getter 与 `@Data` 风格统一；`SEPERATOR` 等拼写修正。
4. **phoenix 后续项**：见附录 A 与 phoenix 方案文档。

---

## 8. 实施清单

- [x] 拉 `feat-alarm-optimization` 分支（自 `release-20261130`）
- [x] 提交①：P0-4 条件修正 + CHANNEL_NOT_CONFIGURED 错误码；P1-9 LB 改名+floorMod；P1-10 `AlarmUtils.maskTokenId`；P1-12 异常处理器独立关闭开关（默认注册）
- [x] 提交②：P0-1 `AlarmTemplateConstant` 改名；P0-2 `throw e`；P0-3 发送隔离 + handler 容错；P0-8 JDBC 通道移除
- [x] 提交③：P0-5 真异步三渠道统一；P0-6 超时配置与接入；P0-7 WeNews break；P1-10/11 渠道侧
- [x] 提交④：T1–T8 单测；`RELEASE-NOTES.md` 新增小节；本文档状态更新为「已实施」
- [x] `mvn clean install`（sparkzxl-framework）
- [x] 配套：`apollo-gateway-server` alarm 版本属性修正（删除 2.0.2-SNAPSHOT 显式声明，走 BOM）
- [x] 下游三仓只读 `mvn compile` 验证
- [x] 下游 5 处调用点 grep 确认无 async=true 使用
- [ ] （可选冒烟）SQL 告警 / 上下线通知各发一条真实消息
- [x] 合回 `release-20261130`
- [ ] SNAPSHOT 发布私服

---

## 附录 A：phoenix-framework 对照评估结论

**结论：需要改造，范围限定为 P0 + 凭证脱敏（已裁决，方案独立落地）。**

phoenix-alarm（`work-framework/phoenix-framework/phoenix-alarm`，`1.0.6-SNAPSHOT`，分支
`release-20261130` @ `307203c`）是 sparkzxl-alarm 的 2022 年早期同源副本（逐字级相同：
`RandomAlarmLoadBalancer`、`WeNews.transfer`、`getAlarmConfig`、两个 executor HTTP 段），
13 项缺陷中 **11 项原样存在**、1 项已消除（P0-2：phoenix 已用 vavr `Try.of().onFailure().andFinally()`
重构，异常类型保留）、1 项部分不成立（`isSupport()` 在 phoenix 有真实调用方）。

关键差异——**phoenix 下游使用面远大于 sparkzxl-alarm**：

- 12 个 work-apollo 仓依赖 phoenix-alarm（quota/pr/purchase/report/auth/dataflow/file/platform/
  financial/api-docking/workflow）；
- `@Alarm` 注解大量打在 **Feign fallback** 上（robotId=`"error"`）——P0-3 的「发送异常吞业务异常」
  在 phoenix 侧直接威胁**降级路径本身的返回**，这是必须优先修复的原因；
- SQL 告警 ×6 仓、上下线通知 ×8 仓、请求日志告警 ×5 仓；全部只用 TEXT/MARKDOWN。

phoenix 修复范围（已裁决）：P0 #3/#4/#5/#6/#7/#8 + P1-10 凭证脱敏；暂缓 P1-9/11/12
（轮询溢出影响小；序列化器与异常处理器注册化横跨 12 仓报文/异常契约，需单独评审）。

**实施方案独立维护于：** `work-framework/phoenix-framework/docs/plan/alarm-optimization-plan-20261213.md`

另：顶层 `AGENTS.md` 记载 phoenix-framework 当前分支为 `feat-localization-adaptive`，实际已是
`release-20261130`，该记载过期，建议顺手更新。
