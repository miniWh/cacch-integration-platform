package com.cacch.integration.manager.wecom.api;

import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;

/**
 * 企微 Webhook 平台级编排接口 — 供各业务域发送告警通知
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComWebhookManager {

    /**
     * 发送平台告警（Markdown，可选 @ 文本消息）
     *
     * <p>非生产环境（且开启 send-only-in-prod）只记录带前缀的日志，不发送企微消息。</p>
     *
     * @param command 告警命令（类型、上下文、去重键等）
     */
    void sendAlert(WebhookAlertCommand command);

    /**
     * 手动触发测试告警（用于验证 Webhook 配置，默认跳过去重）
     *
     * @param command 测试告警命令
     */
    void sendManualTest(WebhookAlertCommand command);
}
