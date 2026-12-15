package com.cacch.integration.common.constant.wecom.message;

/**
 * 企业微信应用消息日志常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComMessageLogConstants {

    private WeComMessageLogConstants() {
    }

    /**
     * 日志业务标识
     */
    public static final String LOG_BIZ = "企业微信消息推送";

    /**
     * 构建日志操作名称
     *
     * @param action 接口中文名称
     * @return 日志操作名称
     */
    public static String buildAction(String action) {
        return action;
    }
}
