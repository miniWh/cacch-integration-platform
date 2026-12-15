package com.cacch.integration.integration.wecom.client;

import com.cacch.integration.common.constant.wecom.message.WeComMessageLogConstants;
import com.cacch.integration.common.constant.wecom.message.WeComMessagePathConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendRequest;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * 企业微信应用消息 HTTP 客户端
 *
 * <p>承载应用消息推送接口调用；access_token 内嵌在 URL query 参数中，
 * 由上层 Manager 解析 {@code wecom.message} 配置后传入。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
public class WeComMessageClient extends AbstractWeComClient {

    public WeComMessageClient(RestTemplateHttpClient httpClient) {
        super(httpClient);
    }

    /**
     * 发送应用消息
     *
     * @param accessToken 企微 access_token，不可为空
     * @param request     消息请求体
     * @return 消息 ID 与无效接收人
     */
    public WeComMessageSendResponse sendMessage(String accessToken, WeComMessageSendRequest request) {
        String url = String.format(WeComMessagePathConstants.MESSAGE_SEND_URL, accessToken);
        try {
            return postJson(url, request, WeComMessageSendResponse.class,
                    WeComMessageLogConstants.LOG_BIZ, WeComMessageLogConstants.buildAction("发送应用消息"));
        } catch (RestClientException e) {
            log.error("【WeComMessage】发送应用消息 HTTP 异常", e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "企业微信发送应用消息超时", e);
        }
    }
}
