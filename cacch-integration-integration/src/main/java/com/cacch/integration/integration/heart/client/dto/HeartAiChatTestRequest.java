package com.cacch.integration.integration.heart.client.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * AI 模型连通性测试请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HeartAiChatTestRequest {

    /**
     * 待测试的模型 ID（为空时取配置的模型）
     */
    private String model;

    /**
     * 测试提示词（为空时取默认提示词）
     */
    private String prompt;
}
