package com.cacch.integration.common.constant.wecom.message;

/**
 * 企业微信应用消息接口地址常量
 *
 * <p>企微 API 域名固定为 qyapi.weixin.qq.com，access_token 内嵌在 URL query 参数中，
 * 故此处直接声明完整 URL 模板（%s 为 access_token 占位符）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComMessagePathConstants {

    private WeComMessagePathConstants() {
    }

    /**
     * 发送应用消息 API 地址（POST）
     */
    public static final String MESSAGE_SEND_URL = "https://qyapi.weixin.qq.com/cgi-bin/message/send?access_token=%s";
}
