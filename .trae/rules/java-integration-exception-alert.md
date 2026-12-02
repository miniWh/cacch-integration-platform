# 接口异常 Webhook 告警规范

适用：Service 层调用第三方系统接口（NC、CRM、企微、iHR、客如云等）发生异常时的告警。与 `java-third-party-integration.md`、`java-info-logging-on-exit.md` 配合使用；冲突时以 `project_rules.md` 为准。

---

## 一、强制链路（不得简化）

```
Client（异常转 BizException）
  → Service（catch BizException：ERROR 日志 + publishEvent + 重抛）
  → Manager 监听器（@EventListener：WebhookAlertCommand + IWeComWebhookManager.sendAlert）
  → 企微群机器人
```

- **禁止** Service 直接注入 `IWeComWebhookManager` 或 `WeComWebhookClient`（service 不能反向依赖 manager）。
- **禁止**在 Client 层发告警；Client 只负责把 HTTP/业务失败统一转换为 `BizException`。
- 告警只是旁路通知，**不得吞掉异常**：Service 发布事件后必须原样重抛，保持原有错误码与语义。

## 二、Service 层写法

- 仅捕获 `BizException`（接口异常已由 Client 统一转换），捕获后按顺序执行：
  1. `log.error` 记录终止原因；
  2. `applicationEventPublisher.publishEvent(new {业务域}...FailedEvent(...))`；
  3. `throw e`。
- 事件放在 `common.event.{biz}` 包，使用 `record`，字段至少包含：定位键（账号/单号/轮次）与 `reason`。
- 非接口异常（参数校验失败等）是否告警按业务决定；默认仅告警接口异常。

```java
} catch (BizException e) {
    log.error("【{}】获取 Token 终止, reason={}", BIZ, e.getMessage());
    applicationEventPublisher.publishEvent(new NcTokenFetchFailedEvent(ncProperties.getUsercode(), e.getMessage()));
    throw e;
}
```

## 三、告警类型登记

- 新告警必须在 `common.enums.wecom.WebhookAlertEnum` 登记一个常量：
  `({biz}, 标题, 默认告警对象, 去重前缀, 是否@手机号)`。
- 调用方只传动态信息（`subject` / `context` / `errorMessage` / `dedupId`），**禁止**重复书写业务域、标题、去重类型。
- 去重键 `dedupId` 使用可定位业务键（如 `usercode`、单号、轮次 ID），保证同一问题在告警间隔内不刷屏、不同问题可分别告警。

## 四、Manager 监听器写法

- 位置：`manager.{biz}.listener.{业务域}AlertListener`。
- 发送必须 try-catch 兜底：告警通道异常只记 `log.error`，不得影响业务主流程，不得再次抛出。

```java
@EventListener
public void onTokenFetchFailed(NcTokenFetchFailedEvent event) {
    send(WebhookAlertCommand.builder(WebhookAlertEnum.NC_TOKEN_FAILED)
            .subject("usercode=" + event.usercode())
            .errorMessage(event.reason())
            .dedupId(event.usercode())
            .build());
}

private void send(WebhookAlertCommand command) {
    try {
        weComWebhookManager.sendAlert(command);
    } catch (Exception e) {
        log.error("【{}】告警发送失败, dedupId={}", LOG_BIZ, command.getDedupId(), e);
    }
}
```

## 五、告警触发场景（接口异常判定）

- 调用超时、连接失败、网络异常；
- 三方返回非成功返回码或 `success=false`；
- 响应为空、关键字段缺失（如 token 为空）；
- 鉴权失败、凭证未配置。

## 六、自查清单

- [ ] Service 捕获 `BizException` 后已 `publishEvent` 并原样重抛
- [ ] 事件位于 `common.event.{biz}`，字段含定位键与 `reason`
- [ ] `WebhookAlertEnum` 已登记告警类型（biz / 标题 / 去重前缀 / @ 策略）
- [ ] Manager 监听器通过 `IWeComWebhookManager` 发送，异常已兜底
- [ ] `dedupId` 使用可定位业务键，避免刷屏
- [ ] 告警内容不含 token、appKey、secret 等凭证
- [ ] `mvn -DskipTests compile` 通过
