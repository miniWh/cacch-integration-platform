package com.cacch.integration.integration.heart.client.dto;

import lombok.Data;

/**
 * AI 模型连通性测试结果
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class HeartAiChatTestResponse {

    /**
     * 实际请求的接口基础地址
     */
    private String baseUrl;

    /**
     * 实际请求的模型 ID
     */
    private String model;

    /**
     * 网关返回的 HTTP 状态码，请求未到达网关时为空
     */
    private Integer httpStatus;

    /**
     * 耗时（毫秒）
     */
    private long durationMs;

    /**
     * 模型回复正文
     */
    private String content;

    /**
     * 网关原始响应报文
     */
    private String rawBody;

    /**
     * 异常信息，无异常时为空
     */
    private String error;
}
