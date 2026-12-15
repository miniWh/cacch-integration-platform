package com.cacch.integration.service.wecom.api.impl;

import com.cacch.integration.common.constant.wecom.message.WeComMessageConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.WeComMessageClient;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendRequest;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendResponse;
import com.cacch.integration.service.wecom.api.IWeComMessageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 企微应用消息服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeComMessageServiceImpl implements IWeComMessageService {

    private final WeComMessageClient weComMessageClient;

    @Override
    public WeComMessageSendResponse sendText(String accessToken, Long agentId, List<String> userIds, String content) {
        String touser = buildTouser(userIds);
        WeComMessageSendRequest request = WeComMessageSendRequest.builder()
                .touser(touser)
                .msgtype(WeComMessageConstants.MSG_TYPE_TEXT)
                .agentid(agentId)
                .safe(WeComMessageConstants.DEFAULT_SAFE)
                .text(WeComMessageSendRequest.TextBody.builder().content(content).build())
                .build();
        try {
            WeComMessageSendResponse response = weComMessageClient.sendMessage(accessToken, request);
            assertWeComSuccess(response);
            if (StringUtils.hasText(response.getInvalidUser())) {
                log.warn("【WeComMessage】部分接收人无效, touser={}, invaliduser={}", touser, response.getInvalidUser());
            }
            return response;
        } catch (BizException e) {
            log.error("【WeComMessage】发送应用消息失败, touser={}, errCode={}, reason={}", touser, e.getCode(), e.getMessage(), e);
            throw e;
        }
    }

    /**
     * 拼接接收人：去空白、去重后以 | 连接
     *
     * @param userIds 接收人列表
     * @return 企微 touser 字段值
     */
    private String buildTouser(List<String> userIds) {
        String touser = userIds == null ? "" : userIds.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .collect(Collectors.joining(WeComMessageConstants.TOUSER_SEPARATOR));
        if (!StringUtils.hasText(touser)) {
            throw new BizException(ResultCode.PARAM_INVALID, "接收人不能为空");
        }
        return touser;
    }

    private void assertWeComSuccess(WeComMessageSendResponse response) {
        if (!response.isSuccess()) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, String.format("企业微信发送应用消息失败, errcode=%d, errmsg=%s",
                    response.getErrCode(), response.getErrMsg()));
        }
    }
}
