# OTel 改造收口执行计划

日期：2026-11-26  
状态：待执行  
范围：本工作空间内已 checkout 的服务；无其他外部下游  
约束：不 push、不 deploy、不发版；所有改造和合入使用独立分支；发布窗口单独授权

## 当前基线

### Spark Framework

仓库：`spark/sparkzxl-framework`

```text
feature-2.0.1            第 0 片 + 1a 非破坏状态；当前本地 Maven 2.0.1-SNAPSHOT 对应此状态
feature-2.0.1-otel       完整 OTel breaking 改造、P2 测试、contributor 注册修复
```

关键提交：

```text
84054d3b feat(context): add otel context propagation registry
78cc65fe refactor(gateway): retire sparkzxl-gateway-plugin
86d5ca07 test(context): cover datasource contributor
```

### Phoenix Framework

仓库：`work-framework/phoenix-framework`

```text
feature-otel-p1-log-correlation       P1：日志与 trace 关联
feature-otel-p2-single-implementation P1 + P2：单一 OTel 实现
```

关键提交：

```text
0d64951 feat(otel): correlate phoenix logs with trace
ce916bb test(otel): cover phoenix mdc trace source
a249c8b refactor(otel): adopt single otel implementation
```

### Gateway

仓库：`work-apollo/apollo-gateway`

```text
feature-otel-trace       G1 改造
master                   保持远端基线，不含 G1
```

## 明确排除

```text
data-gateway             等 Spark 2.0.1 完成后，再升级/合并到 3.x 线单独改造
apollo-gateway-proxy     已废弃，不修、不验收
apollo-gateway-server    独立实现，不在范围
```

## 任务 A：Spark OTel 分支合入与本地集成验证

### 目标

将 Spark 完整 OTel 分支合入本地 `feature-2.0.1`，并以合并后的本地 `2.0.1-SNAPSHOT` 完成消费方集成验证。

### 步骤

1. 在 `spark/sparkzxl-framework` 检查：

   ```text
   feature-2.0.1
   feature-2.0.1-otel
   ```

2. 切到 `feature-2.0.1`，合并 `feature-2.0.1-otel`。
3. 执行：

   ```bash
   mvn clean install -DskipTests
   mvn test -pl sparkzxl-spi,sparkzxl-core
   ```

4. 验证以下消费方分支：

   ```text
   work-apollo/apollo-gateway        feature-otel-trace
   spark/spark-iam-server            feature-2.0.1-otel
   work-apollo/apollo-platform       feature-2.0.1-otel
   work-apollo/apollo-user-center    feature-2.0.1-otel
   work-apollo/apollo-iam-server     feature-2.0.1-otel
   work-apollo/apollo-workflow       feature-2.0.1-otel
   work-apollo/apollo-api-docking    feature-2.0.1-otel
   spark/spark-data-protection       feature-2.0.1-otel
   ```

5. 逐仓执行：

   ```bash
   mvn clean install -DskipTests
   ```

6. 记录每个仓库的编译结果、源码适配、阻塞项。

### 验收

- `feature-2.0.1` 合并后 JDK 8 编译通过。
- `sparkzxl-spi`、`sparkzxl-core` 测试通过。
- 上述消费方分支使用合并后的本地 `2.0.1-SNAPSHOT` 编译通过。
- 无 push、无 deploy、无发版。

## 任务 B：Phoenix OTel 分支合入与本地集成验证

### 目标

将 Phoenix P1/P2 改造合入集成分支，并以合并后的本地 `1.0.6-SNAPSHOT` 完成 Phoenix 消费方兼容验证。

### 步骤

1. 确认分支：

   ```text
   feature-otel-p1-log-correlation
   feature-otel-p2-single-implementation
   ```

2. 将 P2 分支合入指定集成分支。
3. 执行：

   ```bash
   mvn clean install -DskipTests
   mvn test -pl phoenix-boot-starter,phoenix-core,phoenix-datasource-starter
   ```

4. 验证以下消费方分支：

   ```text
   apollo-auth          feature-otel-p1-log-correlation
   apollo-dataflow      feature-otel-p1-log-correlation
   apollo-purchase      feature-otel-p1-log-correlation
   apollo-quota         feature-otel-p1-log-correlation
   apollo-report        feature-otel-p1-log-correlation
   ```

### 验收

- Phoenix 编译和指定模块测试通过。
- 除既有 blocker 外，消费方编译通过。
- SkyWalking、TTL MDC adapter、old tid 门禁为 0。
- 不 push、不 deploy、不发版。

## 任务 C：解决 `apollo-quota` 与 `apollo-dataflow-sdk` 既有版本不匹配

### 事实

`apollo-quota` 依赖：

```text
org.apollo.dataflow:apollo-dataflow-sdk:1.0.8-SNAPSHOT
```

quota 期望字段：

```java
setConfirmStatus(int)
setConfirmerId(String)
setConfirmerName(String)
```

当前本地 dataflow OTel 分支 SDK 缺少上述字段，导致 quota 编译失败。该问题与 OTel 改造无关，应独立处理。

### 可选方案

1. 在 `apollo-dataflow` 独立分支补齐 SDK 字段。
2. 或调整 `apollo-quota` 使用的 SDK 版本。
3. 或修改 quota 调用逻辑适配当前 SDK。

### 验收

```bash
mvn clean install -DskipTests
```

quota 编译通过，且不回退 trace 适配。

## 任务 D：OTel Agent 与 SLS 环境验收

### 目标

在 dev/test 环境完成运行期验收。本地验证不能替代本任务。

### 前置

- OTel Java Agent `v2.34.0`
- SHA256 校验通过
- 三个 exporter 按环境策略显式配置
- 日志 pattern 覆盖可用
- SLS 字段索引已创建

### 验证

1. Spark 服务请求线程日志包含 `trace_id`。
2. Phoenix 服务请求线程日志包含 `trace_id`。
3. gateway 与下游 `traceparent` 续链。
4. legacy `traceId` 写入 `upstream_trace_id`。
5. `@Async`、自建线程池、`CompletableFuture`、`new Thread` 按预期传播。
6. `@Scheduled` / XXL-JOB 记录实际传播结论。
7. 并发请求 MDC 不串号。
8. SLS `trace_id` 可查，且 `tenantId` 字段仍存在。
9. gateway G2：网关与下游 trace id 一致。

### 验收

- dev/test 分别取证。
- 不宣称生产验收。
- 所有未覆盖线程模型写入已知限制。

## 任务 E：分支清理与最终 release 准备

### 目标

在 A/B/C/D 完成后，整理最终发版物料。

### 步骤

1. 汇总所有 OTel feature 分支和提交。
2. 按窗口合入目标分支。
3. 清理已合入分支。
4. 确认 artifact 版本、release notes、回滚方案。
5. 最终发版仍需单独授权。

## 推荐顺序

```text
A Spark 合入与本地集成验证
B Phoenix 合入与本地集成验证
C quota/dataflow-sdk blocker
D SLS + OTel agent 环境验收
E release 准备
```

A 和 B 可并行，但建议分别开任务执行。
