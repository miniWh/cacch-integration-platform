package com.cacch.integration.common.constant.wecom.message;

/**
 * 企业微信应用消息常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComMessageConstants {

    private WeComMessageConstants() {
    }

    /**
     * 消息类型 — 文本
     */
    public static final String MSG_TYPE_TEXT = "text";

    /**
     * 默认是否保密消息：0 普通消息
     */
    public static final int DEFAULT_SAFE = 0;

    /**
     * 多个接收人 UserID 的分隔符
     */
    public static final String TOUSER_SEPARATOR = "|";

    /**
     * 消息推送应用在 token 缓存中的业务标识
     */
    public static final String MESSAGE_APP_KEY = "message";
}
