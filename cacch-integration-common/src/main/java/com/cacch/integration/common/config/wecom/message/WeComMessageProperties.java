package com.cacch.integration.common.config.wecom.message;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.util.CollectionUtils;

import java.util.List;

/**
 * 企微应用消息推送配置 — 对应 yml 的 {@code wecom.message}
 *
 * <p>与 {@code wecom.apps} 相互独立：消息推送使用单独的自建应用凭证，
 * secret 必须由环境变量 {@code WECOM_MESSAGE_SECRET} 注入，禁止写入版本库。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
@ConfigurationProperties(prefix = "wecom.message")
public class WeComMessageProperties {

    /**
     * 企业 ID
     */
    private final String corpid;

    /**
     * 自建应用 AgentId（发送应用消息必填）
     */
    private final Long agentId;

    /**
     * 自建应用凭证密钥
     */
    private final String secret;

    /**
     * 默认接收人 UserID 列表，调用方未指定时使用
     */
    private final List<String> defaultUsers;

    @ConstructorBinding
    public WeComMessageProperties(String corpid, Long agentId, String secret, List<String> defaultUsers) {
        this.corpid = corpid;
        this.agentId = agentId;
        this.secret = secret != null ? secret : "";
        this.defaultUsers = defaultUsers != null ? List.copyOf(defaultUsers) : List.of();
    }

    /**
     * 解析实际接收人：入参为空时回落默认接收人
     *
     * @param userIds 调用方指定接收人，可为空
     * @return 实际接收人列表
     */
    public List<String> resolveUsers(List<String> userIds) {
        return CollectionUtils.isEmpty(userIds) ? defaultUsers : userIds;
    }
}
