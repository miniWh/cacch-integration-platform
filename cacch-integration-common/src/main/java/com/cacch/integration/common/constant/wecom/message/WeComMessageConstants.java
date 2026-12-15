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

    /**
     * 环境标识 — 开发环境
     */
    public static final String ENV_DEV = "开发环境";

    /**
     * 环境标识 — 测试环境
     */
    public static final String ENV_TEST = "测试环境";

    /**
     * 环境标识 — 正式环境
     */
    public static final String ENV_PROD = "正式环境";

    /**
     * 环境标识 — 未识别的环境
     */
    public static final String ENV_UNKNOWN = "未知环境";

    /**
     * 环境标识模板，如【测试环境】
     */
    public static final String ENV_TEMPLATE = "【%s】";

    /**
     * 业务标识模板，如业务：会议同步
     */
    public static final String BIZ_TEMPLATE = "业务：%s";

    /**
     * 头部标注与消息正文的分隔符
     */
    public static final String CONTENT_LINE_SEPARATOR = "\n";
}
