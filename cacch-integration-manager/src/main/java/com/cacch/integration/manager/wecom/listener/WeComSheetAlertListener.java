package com.cacch.integration.manager.wecom.listener;

import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import com.cacch.integration.common.event.wecom.WeComSheetQueryFailedEvent;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 企微在线表格查询失败告警监听器
 *
 * <p>监听 Service 层发布的查询失败事件，经 {@link IWeComWebhookManager} 发送企微告警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComSheetAlertListener {

    private final IWeComWebhookManager weComWebhookManager;

    /**
     * 在线表格查询失败告警
     *
     * @param event 查询失败事件
     */
    @EventListener
    public void onQueryFailed(WeComSheetQueryFailedEvent event) {
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(WebhookAlertEnum.WECOM_SHEET_QUERY_FAILED)
                    .subject(event.docId())
                    .context(event.action())
                    .errorMessage(event.reason())
                    .dedupId(event.docId() + ":" + event.action())
                    .build());
        } catch (Exception e) {
            log.error("【企微在线表格】告警发送失败, docId={}, action={}", event.docId(), event.action(), e);
        }
    }
}
