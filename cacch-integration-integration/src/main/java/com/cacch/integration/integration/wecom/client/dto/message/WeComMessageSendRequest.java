package com.cacch.integration.integration.wecom.client.dto.message;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * 企微发送应用消息请求
 *
 * <p>支持 text 与 markdown 两种类型，text 与 markdown 互斥赋值，
 * 未赋值字段不参与序列化。</p>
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
     * 消息类型：text 或 markdown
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
     * markdown 消息体
     */
    private MarkdownBody markdown;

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

    /**
     * markdown 消息内容
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class MarkdownBody {

        /**
         * markdown 内容，最长 4096 字节；仅企业微信客户端可见
         */
        private String content;
    }
}
