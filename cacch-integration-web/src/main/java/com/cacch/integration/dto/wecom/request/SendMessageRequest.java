package com.cacch.integration.dto.wecom.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

/**
 * 企微应用消息发送请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class SendMessageRequest {

    /**
     * 接收人 UserID 列表，为空时使用配置默认接收人；@all 表示应用可见范围内全员
     */
    private List<String> userIds;

    /**
     * 业务标识，如「会议同步」；为空时消息头不含业务段
     */
    private String biz;

    /**
     * 消息类型：text 或 markdown；为空时默认 markdown
     */
    private String msgType;

    /**
     * 消息内容
     */
    @NotBlank(message = "消息内容不能为空")
    private String content;
}
