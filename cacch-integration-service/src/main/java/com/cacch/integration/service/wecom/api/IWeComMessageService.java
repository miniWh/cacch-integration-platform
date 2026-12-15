package com.cacch.integration.service.wecom.api;

import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendResponse;

import java.util.List;

/**
 * 企业微信应用消息服务接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComMessageService {

    /**
     * 发送文本应用消息
     *
     * @param accessToken 企微 access_token，不可为空
     * @param agentId     自建应用 AgentId，不可为空
     * @param userIds     接收人 UserID 列表，不可为空
     * @param content     消息内容，不可为空
     * @return 消息 ID 与无效接收人
     * @throws BizException 企微返回非成功错误码时抛出
     */
    WeComMessageSendResponse sendText(String accessToken, Long agentId, List<String> userIds, String content);
}
