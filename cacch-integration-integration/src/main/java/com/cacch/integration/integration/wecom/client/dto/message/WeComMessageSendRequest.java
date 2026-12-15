package com.cacch.integration.integration.wecom.client.dto.message;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * 企微发送应用消息请求
 *
 * <p>首期仅支持 text 类型，未赋值字段不参与序列化。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComMessageSendRequest {

    /**
     * 接收人 UserID 列表，多个用 | 分隔，@all 表示应用可见范围内全员
     */
    private String touser;

    /**
     * 消息类型，固定为 text
     */
    private String msgtype;

    /**
     * 企业应用 AgentId
     */
    private Long agentid;

    /**
     * 是否为保密消息：0 否，1 是
     */
    private Integer safe;

    /**
     * 文本消息体
     */
    private TextBody text;

    /**
     * 文本消息内容
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class TextBody {

        /**
         * 消息内容，最长 2048 字节
         */
        private String content;
    }
}
