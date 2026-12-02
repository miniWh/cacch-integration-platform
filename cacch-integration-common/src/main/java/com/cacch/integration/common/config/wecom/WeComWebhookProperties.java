package com.cacch.integration.common.config.wecom;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 企微群机器人 Webhook 配置 — 用于同步异常告警等通知
 *
 * <p>在企微群聊 → 群机器人 → 添加机器人 → 复制 Webhook 地址中的 key 填入 {@code wecom.webhook.key}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
@ConfigurationProperties(prefix = "wecom.webhook")
public class WeComWebhookProperties {

    private final boolean enabled;
    private final String key;
    private final List<String> mentionMobiles;
    private final long alertIntervalSeconds;
    /**
     * -- GETTER --
     * 是否仅在 prod 环境真正发送，非生产环境只记录日志
     */
    private final boolean sendOnlyInProd;

    public WeComWebhookProperties(boolean enabled, String key, List<String> mentionMobiles,
                                  long alertIntervalSeconds, Boolean sendOnlyInProd) {
        this.enabled = enabled;
        this.key = key != null ? key : "";
        this.mentionMobiles = mentionMobiles != null ? List.copyOf(mentionMobiles) : List.of();
        this.alertIntervalSeconds = alertIntervalSeconds > 0 ? alertIntervalSeconds : 1800L;
        this.sendOnlyInProd = sendOnlyInProd == null || sendOnlyInProd;
    }

    /**
     * 配置是否可用于发送（enabled 且 key 非空）
     *
     * @return 是否可发送 Webhook 消息
     */
    public boolean isReady() {
        return !enabled || key.isBlank();
    }
}
