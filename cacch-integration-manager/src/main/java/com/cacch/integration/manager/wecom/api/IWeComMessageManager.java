package com.cacch.integration.manager.wecom.api;

import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendResponse;

import java.util.List;

/**
 * 企业微信应用消息编排接口（对外唯一入口）
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComMessageManager {

    /**
     * 发送文本应用消息（内部自动获取 access_token 与 AgentId，并拼接环境与业务标注）
     *
     * @param userIds 接收人 UserID 列表，为空时使用 {@code wecom.message.default-users}
     * @param biz     业务标识，可为空；为空时消息头不含业务段
     * @param content 消息内容
     * @return 消息 ID 与无效接收人
     * @throws BizException 鉴权或发送失败时抛出
     */
    WeComMessageSendResponse sendText(List<String> userIds, String biz, String content);
}
