# AGENTS.md · sparkzxl-framework

spark 层面后端基座框架：Spring Boot starter 组件体系 + `sparkzxl-dependencies` BOM，统一 API 响应格式、DDD 分层封装与常用中间件接入。业务仓（apollo-user-center、apollo-iam-server、spark-data-protection 等）经 BOM 接入本框架。工作区通用规则见顶层 AGENTS.md；Java/Spring 编码、重构、评审默认先加载 `java-development-guide` 规范技能，本文件负责版本线、模块边界与验证命令，冲突时以本文件为准。

## 版本线与分支（2026-12-13 用户裁决）

- **开发以 `feature-2.0.1` 为基准**：2.x 线 = Java 8 · Spring Boot 2.7.x，版本 `2.0.1-SNAPSHOT`。
- `master` 与 `feature-2.0.1` 保持同步（2.x 线）；`master-3.x` 与 `feature-3.x` 保持同步（3.x 线）。`release-20261130` 已回流 `master` 并删除。
- `master-3.x` / `feature-3.x`：3.x 线 = Java 21 · Spring Boot 3.x · Jakarta，版本 `3.0.1-SNAPSHOT`；仅在明确要求 3.x 时使用，2.x 修复需回流 3.x。
- `feature-2.0.2` 已作废（保留分支仅供历史查阅）。
- 远端以 gitee `origin` 为准；`github` 远端（个人 fork）不要求同步。

## 技术基线（2.x 线）

| 项 | 值 |
|---|---|
| Java / Spring | Java 8 · Spring Boot 2.7.18 · Spring Cloud 2021.0.9 · Spring Cloud Alibaba 2021.1 |
| ORM | MyBatis Plus 3.5.3 · Druid · dynamic-datasource · 金仓 kingbase8 驱动 |
| 注册配置 | Nacos（client 锁 2.5.1，原因见「版本与依赖约束」） |
| 可观测 | OpenTelemetry 1.45.0 为唯一 trace 实现（OTel Java Agent 挂载后才有 span） |
| 构建 | Maven 多模块聚合（父 POM + 34 个一级模块），Lombok 全局依赖 |

版本一律由 `sparkzxl-dependencies` BOM 托管；BOM 与父 POM 同版本演进（`${project.version}` import），子模块不写第三方版本号，BOM 未托管的依赖才在子模块显式声明。

## 模块地图

| 分组 | 模块 |
|---|---|
| 基础内核 | `sparkzxl-annotation`（公共注解）、`sparkzxl-common`（client 通用封装）、`sparkzxl-core`（核心工具/web/AOP 支撑）、`sparkzxl-spi`、`sparkzxl-uid`（分布式 ID） |
| Web / RPC | `sparkzxl-web-starter`（统一响应/异常/Undertow）、`sparkzxl-patterns-starter`、`sparkzxl-rpc`（聚合 feign / dubbo / grpc） |
| 一站式聚合 | `sparkzxl-boot-starter` = core + mybatis + datasource + log + swagger + web + retrofit + actuator/prometheus，业务宿主默认入口 |
| 数据访问 | `sparkzxl-mybatis-starter`（MP 封装 + 慢 SQL 监控）、`sparkzxl-datasource-starter`（动态数据源 + Seata）、`sparkzxl-cache-starter`（Redis + Caffeine）、`sparkzxl-data-scope`（数据权限 core + starter） |
| 分布式 | `sparkzxl-bootstrap-starter`（spring-cloud bootstrap 装配）、`sparkzxl-distributed-cloud-starter`（Nacos 注册配置 + Feign）、`sparkzxl-distributed-dubbo-starter`、`sparkzxl-distributed-lock`（redis / redisson / zookeeper 三实现）、`sparkzxl-data-sync`（nacos / zookeeper / websocket 配置同步） |
| 可观测 | `sparkzxl-log-starter`（logstash / kafka / aliyun-sls appender，**依赖 alarm-core 做日志报警联动**）；trace 能力已并入 OTel 单一实现 |
| 安全认证 | `sparkzxl-jwt-starter`（nimbus-jose-jwt）、`sparkzxl-oauth2-resource-starter`（resource server + webflux）、`sparkzxl-user-starter`、`sparkzxl-signature`（client / server / core） |
| 集成扩展 | `sparkzxl-alarm`（core + starter + dingtalk / wetalk / feishutalk 渠道）、`sparkzxl-oss`（core + starter + aliyun / minio / rustfs executor）、`sparkzxl-mail-starter`、`sparkzxl-sms-starter`（阿里 / 腾讯）、`sparkzxl-drools-starter`、`sparkzxl-job-executor-starter`（xxl-job）、`sparkzxl-sentinel-starter`、`sparkzxl-swagger-starter`（knife4j）、`sparkzxl-elasticsearch-starter`、`sparkzxl-mongodb-starter` |
| 工具 | `sparkzxl-dependencies`（BOM）、`sparkzxl-maven-archetype`（DDD 分层脚手架原型，Boot 2.7 / JDK 8） |

- 多模块仓内子模块命名 `sparkzxl-<域>-<core\|starter\|渠道>`；包根统一 `com.github.sparkzxl.<功能域>`（core / web / mybatis / cache / log / user / oauth / spi / client）。
- `sparkzxl-signature`（本仓组件）与 `spark/spark-signature/`（跨系统统一签名协议独立仓）名称相近，职责不同勿混淆。

## 构建与验证

| 项 | 命令 / 值 |
|---|---|
| 2.x 编译/测试 | `export JAVA_HOME=$(/usr/libexec/java_home -v 1.8)` 后 `mvn test` |
| 3.x 编译/测试 | 默认 JDK 21，`mvn test`（字节码 `release 21`） |
| 模块选择 | 聚合 POM 不展开子模块：用 `-pl :模块名` 坐标形式（如 `-pl :sparkzxl-alarm-core,... -am`），不用目录路径 |
| 切换版本线后 | 先 `mvn clean` 清理 target，避免另一条线（Java 8/21）的 class 残留导致 surefire 加载失败 |
| 测试分布 | oss-core（13）、core（5）、alarm-core（4）、spi（3）为测试密集模块；多数 starter 无测试，验证以受影响模块编译 + 既有测试为准 |

CI（`.gitlab-ci.yml`）：`pages` 仅发布 docs；`archetype-verify`（手动触发）全量 install 后跑 archetype 集成测试（生成示例工程 + ArchUnit 分层守护）——starter 破坏生成项目可编译性的变更在此红灯，动公共 API 时建议本地手动执行。

## 版本与依赖约束

- **nacos-client 锁 2.5.1**：2.5.4 在 dev 环境 Nacos server 2.2.3 的 gRPC 配置通道间歇性断流（`INTERNAL: Encountered end-of-stream mid-frame`，实测断流 6→0），升级前先复测。
- **trace 键是 `trace_id`**：OTel 单一实现改造后 `tid` 已硬切移除，自定义 pattern 用 `%X{trace_id:-}`，SLS `mdcFields` 同步；`spring.trace.type`（skywalking / local / otel）已整体删除。破坏性变更清单见 `RELEASE-NOTES.md`。
- `sparkzxl-gateway-plugin` 与 `sparkzxl-gateway-plugin-autoconfigure` 已退役不再发布，勿新增引用。
- Maven 资源分隔符是 `@`（非 `${}`）；pem / pfx / p12 / key / jks / db / xdb / txt / jar 排除在资源过滤外。
- 框架禁止反向依赖任何业务仓 / 产品仓；与 `work-framework/phoenix-framework` 平行存在、不做合并假设。
- 跨仓同名能力（慢 SQL 监控、MP wrapper PII 兜底、OSS 租户解析等）修复时参照 phoenix 对齐惯例：同一缺陷两边同步修，commit message 标注「对齐 phoenix」。

## 注意事项

- `.idea/workspace.xml` 由 IDE 持续写入，切分支前 `git stash push -- .idea/workspace.xml` 暂存，完成后恢复；与代码无关，不得提交。
- 根目录 `sparkzxl-trace-starter/` 仅剩本地 `target/` 构建残留：git 未跟踪、不在 `<modules>`、无 starter 引用，不是模块，勿误改。
- `docs/plan/` 实施计划文档随对应批次入库；文档状态与 checklist 只勾选实际完成项。
- 类 / 方法注释模板与编码惯例以 `java-development-guide` 为准，本仓不另立模板。

## 文档索引

| 内容 | 位置 |
|---|---|
| 使用者教程与组件文档 | `README.md`、`docs/forward/component/` |
| alarm 优化方案（已实施） | `docs/plan/alarm-optimization-plan-20261213.md` |
| OTel 单一实现改造方案 | `docs/plan/otel-trace-refactor-plan-20261126.md` |
| 破坏性变更与迁移指南 | `RELEASE-NOTES.md` |
| docsify 文档站入口 | `docs/index.html`（CI pages 发布） |
