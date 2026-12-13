# Release Notes

## 2.0.1-SNAPSHOT (alarm 优化)

### Breaking Changes

- `async=true` 时，发送接口返回成功的含义从「发送完成」变为「已受理」。最终结果由 `AlarmAsyncCallback` 或 `AlarmExceptionCallback` 通知。

## 2.0.1-SNAPSHOT (OTel 单一实现改造)

### Breaking Changes

- 日志链路键从 `tid` 硬切为 `trace_id`，不保留别名。自定义 pattern 必须把 `%X{tid}` 改为 `%X{trace_id:-}`；SLS `mdcFields` 必须同步迁移。
- `spring.trace.type` 整体移除，不再支持 `skywalking` / `local` / `otel` 选择。`spring.trace.enabled=false` 时完全不装配 trace 过滤器与 `TraceIdContext`。
- OpenTelemetry 是唯一 trace 实现。未挂 OTel Java Agent 时没有 span，也不本地生成 trace id。
- `apm-toolkit-trace`、`apm-toolkit-logback-1.x`、`apm-toolkit-webflux` 从 sparkzxl-framework 自身依赖树移除；依赖 phoenix-framework 的消费方仍可能由 phoenix 传递这些 toolkit，需等待 phoenix P1/P2。
- `TraceTypeEnum`、`SkywalkingTraceIdContext`、`LocalTraceIdContext` 删除。
- `sparkzxl-gateway-plugin` 与 `sparkzxl-gateway-plugin-autoconfigure` 退役，不再发布。
- `RequestLocalContextHolder.traceId()` 从 `"N/A"` 改为无 span 时的空字符串，并改为只读投影；该方法已标记废弃，后续版本删除。
- `SpringContextUtils.getTraceId()` 无值时返回空字符串，不再返回 `null`。

### Migration

```xml
<!-- before -->
%X{tid}
<!-- after -->
%X{trace_id:-}
```

```xml
<!-- before -->
<mdcFields>tenantId,tid</mdcFields>
<!-- after -->
<mdcFields>tenantId,trace_id</mdcFields>
```

- 跨服务 trace 关联只依赖 W3C `traceparent`；`traceId` 业务头仅在非 span 来源的兼容投影下写入，OTel span 场景一律抑制。
- SLS 字段索引、查询、仪表盘与告警必须在同一窗口完成 `tid` 到 `trace_id` 迁移。
