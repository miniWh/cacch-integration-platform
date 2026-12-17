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

import java.nio.charset.StandardCharsets;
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
    public WeComMessageSendResponse sendMessage(String accessToken, Long agentId, List<String> userIds,
                                                String msgType, String content) {
        if (!StringUtils.hasText(content)) {
            log.info("【WeComMessage】消息内容为空, 终止发送");
            throw new BizException(ResultCode.PARAM_INVALID, "消息内容不能为空");
        }
        String touser = buildTouser(userIds);
        String actualType = resolveMsgType(msgType);
        String finalContent = truncateByBytes(content, maxBytesOf(actualType));
        WeComMessageSendRequest.WeComMessageSendRequestBuilder builder = WeComMessageSendRequest.builder()
                .touser(touser)
                .msgtype(actualType)
                .agentid(agentId)
                .safe(WeComMessageConstants.DEFAULT_SAFE);
        if (WeComMessageConstants.MSG_TYPE_MARKDOWN.equals(actualType)) {
            builder.markdown(WeComMessageSendRequest.MarkdownBody.builder().content(finalContent).build());
        } else {
            builder.text(WeComMessageSendRequest.TextBody.builder().content(finalContent).build());
        }
        try {
            WeComMessageSendResponse response = weComMessageClient.sendMessage(accessToken, builder.build());
            assertWeComSuccess(response);
            if (StringUtils.hasText(response.getInvalidUser())) {
                log.warn("【WeComMessage】部分接收人无效, touser={}, invaliduser={}", touser, response.getInvalidUser());
            }
            return response;
        } catch (BizException e) {
            log.error("【WeComMessage】发送应用消息失败, touser={}, msgType={}, errCode={}, reason={}", touser, actualType, e.getCode(), e.getMessage(), e);
            throw e;
        }
    }

    /**
     * 归一消息类型并校验合法性
     *
     * @param msgType 调用方传入的消息类型，可为空
     * @return 归一后的消息类型，空值回落默认 markdown
     */
    private String resolveMsgType(String msgType) {
        if (!StringUtils.hasText(msgType)) {
            return WeComMessageConstants.DEFAULT_MSG_TYPE;
        }
        String normalized = msgType.trim().toLowerCase();
        if (!WeComMessageConstants.MSG_TYPE_TEXT.equals(normalized) && !WeComMessageConstants.MSG_TYPE_MARKDOWN.equals(normalized)) {
            log.info("【WeComMessage】不支持的消息类型, 终止发送, msgType={}", msgType);
            throw new BizException(ResultCode.PARAM_INVALID, "不支持的消息类型: " + msgType);
        }
        return normalized;
    }

    /**
     * 获取消息类型的字节上限
     *
     * @param msgType 归一后的消息类型
     * @return 字节上限
     */
    private int maxBytesOf(String msgType) {
        return WeComMessageConstants.MSG_TYPE_MARKDOWN.equals(msgType)
                ? WeComMessageConstants.MARKDOWN_MAX_BYTES
                : WeComMessageConstants.TEXT_MAX_BYTES;
    }

    /**
     * 按 UTF-8 字节长度截断内容，超出上限时追加截断提示
     *
     * @param content  待发送内容
     * @param maxBytes 字节上限
     * @return 截断后的内容；未超限时原样返回
     */
    private String truncateByBytes(String content, int maxBytes) {
        int originalBytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (originalBytes <= maxBytes) {
            return content;
        }
        int budget = maxBytes - WeComMessageConstants.TRUNCATED_SUFFIX.getBytes(StandardCharsets.UTF_8).length;
        StringBuilder result = new StringBuilder();
        int used = 0;
        for (int i = 0; i < content.length(); ) {
            int codePoint = content.codePointAt(i);
            int bytes = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8).length;
            if (used + bytes > budget) {
                break;
            }
            result.appendCodePoint(codePoint);
            used += bytes;
            i += Character.charCount(codePoint);
        }
        log.warn("【WeComMessage】消息内容超过字节上限, 已截断, originalBytes={}, maxBytes={}", originalBytes, maxBytes);
        return result.append(WeComMessageConstants.TRUNCATED_SUFFIX).toString();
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
