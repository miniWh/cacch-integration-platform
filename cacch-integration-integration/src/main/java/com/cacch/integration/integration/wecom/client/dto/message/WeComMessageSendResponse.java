package com.cacch.integration.integration.wecom.client.dto.message;

import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 企微发送应用消息响应
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WeComMessageSendResponse extends WeComBaseResponse {

    /**
     * 消息 ID，用于查询消息发送结果
     */
    @JsonProperty("msgid")
    private String msgId;

    /**
     * 无效的接收人 UserID，多个用 | 分隔
     */
    @JsonProperty("invaliduser")
    private String invalidUser;
}
