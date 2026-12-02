package com.cacch.integration.manager.nc.listener;

import com.cacch.integration.common.constant.nc.NcTokenLogConstants;
import com.cacch.integration.common.constant.nc.NcViewQueryLogConstants;
import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import com.cacch.integration.common.event.nc.NcTokenFetchFailedEvent;
import com.cacch.integration.common.event.nc.NcViewQueryFailedEvent;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 用友 NC 告警监听器
 *
 * <p>统一监听 NC 各场景失败事件（Token 获取失败、视图查询失败），
 * 经 {@link IWeComWebhookManager} 发送企微告警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NcAlertListener {

    private final IWeComWebhookManager weComWebhookManager;

    /**
     * Token 获取失败告警
     *
     * @param event 获取失败事件
     */
    @EventListener
    public void onTokenFetchFailed(NcTokenFetchFailedEvent event) {
        send(NcTokenLogConstants.LOG_BIZ, WebhookAlertCommand.builder(WebhookAlertEnum.NC_TOKEN_FAILED)
                .subject("usercode=" + event.usercode())
                .errorMessage(event.reason())
                .dedupId(event.usercode())
                .build());
    }

    /**
     * 视图查询失败告警
     *
     * @param event 查询失败事件
     */
    @EventListener
    public void onViewQueryFailed(NcViewQueryFailedEvent event) {
        send(NcViewQueryLogConstants.LOG_BIZ, WebhookAlertCommand.builder(WebhookAlertEnum.NC_VIEW_QUERY_FAILED)
                .subject("viewname=" + event.viewname() + ", code=" + event.code())
                .context("usercode=" + event.usercode())
                .errorMessage(event.reason())
                .dedupId(event.viewname() + "|" + event.code())
                .build());
    }

    /**
     * 发送告警并兜底异常
     *
     * <p>告警通道异常不得影响业务主流程，仅记录 ERROR 日志。</p>
     *
     * @param biz     日志业务标识
     * @param command 告警命令
     */
    private void send(String biz, WebhookAlertCommand command) {
        try {
            weComWebhookManager.sendAlert(command);
        } catch (Exception e) {
            log.error("【{}】告警发送失败, dedupId={}", biz, command.getDedupId(), e);
        }
    }
}
