package com.cacch.integration.manager.wecom.api.impl;

import com.cacch.integration.common.config.wecom.message.WeComMessageProperties;
import com.cacch.integration.common.constant.wecom.message.WeComMessageConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.dto.message.WeComMessageSendResponse;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import com.cacch.integration.service.wecom.api.IWeComMessageService;
import com.cacch.integration.service.wecom.api.IWeComTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.util.List;

/**
 * 企业微信应用消息编排实现 — 使用 {@code wecom.message} 配置获取 access_token 后调用 Service
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComMessageManagerImpl implements IWeComMessageManager {

    private static final String ACTION_SEND_MESSAGE = "发送应用消息";

    private final Environment environment;
    private final IWeComMessageService weComMessageService;
    private final IWeComTokenService weComTokenService;
    private final WeComMessageProperties weComMessageProperties;

    @Override
    public WeComMessageSendResponse sendMessage(List<String> userIds, String biz, String msgType, String content) {
        List<String> targets = weComMessageProperties.resolveUsers(userIds);
        String finalContent = buildContent(biz, content);
        return execute(targets, () ->
                weComMessageService.sendMessage(resolveAccessToken(), weComMessageProperties.getAgentId(), targets, msgType, finalContent));
    }

    /**
     * 组装带环境与业务标注的文本内容
     *
     * @param biz     业务标识，可为空；为空时不拼业务段
     * @param content 原始消息正文
     * @return 带前缀的文本内容，格式为【环境】业务：xxx 换行后接正文
     */
    private String buildContent(String biz, String content) {
        StringBuilder text = new StringBuilder(String.format(WeComMessageConstants.ENV_TEMPLATE, resolveEnvLabel()));
        if (StringUtils.hasText(biz)) {
            text.append(String.format(WeComMessageConstants.BIZ_TEMPLATE, biz.trim()));
        }
        return text.append(WeComMessageConstants.CONTENT_LINE_SEPARATOR).append(content).toString();
    }

    /**
     * 解析当前激活环境的中文标识
     *
     * @return 环境标识，未识别时返回未知环境
     */
    private String resolveEnvLabel() {
        String[] profiles = environment.getActiveProfiles();
        for (String profile : profiles) {
            String label = mapProfile(profile);
            if (label != null) {
                return label;
            }
        }
        log.info("【WeComMessage】未识别激活环境, profiles={}", String.join(",", profiles));
        return WeComMessageConstants.ENV_UNKNOWN;
    }

    /**
     * 将 Spring profile 映射为中文环境标识
     *
     * @param profile 激活的 profile 名称
     * @return 环境标识，无法识别时返回 null
     */
    private String mapProfile(String profile) {
        return switch (profile.toLowerCase()) {
            case "local", "dev" -> WeComMessageConstants.ENV_DEV;
            case "test" -> WeComMessageConstants.ENV_TEST;
            case "prod" -> WeComMessageConstants.ENV_PROD;
            default -> null;
        };
    }

    private String resolveAccessToken() {
        String corpid = weComMessageProperties.getCorpid();
        String secret = weComMessageProperties.getSecret();
        if (!StringUtils.hasText(corpid) || !StringUtils.hasText(secret) || weComMessageProperties.getAgentId() == null) {
            log.info("【WeComMessage】获取 token 终止, reason=wecom.message 配置不完整");
            log.error("【WeComMessage】wecom.message 配置不完整, corpid={}, agentId={}, secretConfigured={}",
                    corpid, weComMessageProperties.getAgentId(), StringUtils.hasText(secret));
            throw new BizException(ResultCode.PARAM_INVALID, "未配置企微消息推送应用（wecom.message 的 corpid/agentid/secret）");
        }
        return weComTokenService.getAccessToken(corpid, WeComMessageConstants.MESSAGE_APP_KEY, secret);
    }

    private <T> T execute(List<String> userIds, MessageCall<T> call) {
        try {
            return call.run();
        } catch (BizException e) {
            log.info("【WeComMessage】编排层{}终止, userIds={}, reason={}", ACTION_SEND_MESSAGE, userIds, e.getMessage());
            log.error("【WeComMessage】编排层{}失败, errCode={}, errMsg={}", ACTION_SEND_MESSAGE, e.getCode(), e.getMessage());
            throw e;
        } catch (RestClientException e) {
            log.info("【WeComMessage】编排层{}终止, userIds={}, reason={}", ACTION_SEND_MESSAGE, userIds, e.getMessage());
            log.error("【WeComMessage】编排层{} HTTP 异常", ACTION_SEND_MESSAGE, e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "企业微信" + ACTION_SEND_MESSAGE + "超时", e);
        } catch (Exception e) {
            log.info("【WeComMessage】编排层{}终止, userIds={}, reason={}", ACTION_SEND_MESSAGE, userIds, e.getMessage());
            log.error("【WeComMessage】编排层{}发生未知异常", ACTION_SEND_MESSAGE, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "企业微信" + ACTION_SEND_MESSAGE + "失败", e);
        }
    }

    @FunctionalInterface
    private interface MessageCall<T> {
        T run();
    }
}
