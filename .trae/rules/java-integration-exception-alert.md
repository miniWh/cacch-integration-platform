---
description: 第三方接口异常必须通过事件+Manager监听器发送企微Webhook告警
alwaysApply: true
---

# 接口异常 Webhook 告警规范

适用：Service 调用第三方接口（NC、CRM、企微、iHR、客如云等）异常时。与 `java-third-party-integration.md`、`java-info-logging-on-exit.md` 配合；冲突以 `project_rules.md` 为准。

## 一、强制链路（不得简化）

```
Client（异常转 BizException）→ Service（ERROR 日志 + publishEvent + 原样重抛）
→ Manager 监听器（@EventListener + WebhookAlertCommand + IWeComWebhookManager）
→ 企微群机器人
```

- **禁止** Service 直接注入 `IWeComWebhookManager`/`WeComWebhookClient`（违反依赖流向）。
- **禁止** Client 层发告警；告警不得吞异常，发布事件后必须原样重抛，保持错误码与语义。

## 二、实现要求

- Service 仅捕获 `BizException`，依次：`log.error` 终止原因 → `applicationEventPublisher.publishEvent(...)` → `throw e`。
- 事件放 `common.event.{biz}` 包，用 `record`，字段至少含定位键（账号/单号/轮次）与 `reason`。
- 新告警必须在 `common.enums.wecom.WebhookAlertEnum` 登记：`(biz, 标题, 默认对象, 去重前缀, 是否@手机号)`；调用方只传 `subject`/`context`/`errorMessage`/`dedupId`。
- Manager 监听器放 `manager.{biz}.listener`，经 `WebhookAlertCommand` 调用 `IWeComWebhookManager.sendAlert`；发送必须 try-catch 兜底，失败仅记 ERROR，不影响主流程。
- `dedupId` 使用可定位业务键，保证同问题告警间隔内去重、不同问题可分别告警。
- 告警内容禁止包含 token、appKey、secret。

## 三、触发场景

调用超时/连接失败、三方非成功返回码或 `success=false`、响应为空或关键字段缺失、鉴权失败或凭证未配置。

## 四、自查

- [ ] Service 已发布事件并原样重抛
- [ ] 事件含定位键与 reason，位于 `common.event.{biz}`
- [ ] `WebhookAlertEnum` 已登记，`dedupId` 可定位
- [ ] Manager 监听器已兜底异常
- [ ] 告警不含凭证，`mvn -DskipTests compile` 通过
