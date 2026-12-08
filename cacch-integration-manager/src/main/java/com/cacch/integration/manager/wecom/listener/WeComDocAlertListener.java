package com.cacch.integration.manager.wecom.listener;

import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import com.cacch.integration.common.event.wecom.WeComSheetCreateFailedEvent;
import com.cacch.integration.common.event.wecom.WeComSmartSheetCreateFailedEvent;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 企微智能表格创建失败告警监听器
 *
 * <p>监听 Service 层发布的创建失败事件，经 {@link IWeComWebhookManager} 发送企微告警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComDocAlertListener {

    private final IWeComWebhookManager weComWebhookManager;

    /**
     * 智能表格创建失败告警
     *
     * @param event 创建失败事件
     */
    @EventListener
    public void onCreateFailed(WeComSmartSheetCreateFailedEvent event) {
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(WebhookAlertEnum.WECOM_DOC_CREATE_FAILED)
                    .subject(event.docName())
                    .errorMessage(event.reason())
                    .dedupId(event.docName())
                    .build());
        } catch (Exception e) {
            log.error("【企微智能表格】告警发送失败, docName={}", event.docName(), e);
        }
    }

    /**
     * 在线表格文档创建失败告警
     *
     * @param event 创建失败事件
     */
    @EventListener
    public void onSheetCreateFailed(WeComSheetCreateFailedEvent event) {
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(WebhookAlertEnum.WECOM_SHEET_CREATE_FAILED)
                    .subject(event.docName())
                    .errorMessage(event.reason())
                    .dedupId(event.docName())
                    .build());
        } catch (Exception e) {
            log.error("【企微智能表格】告警发送失败, docName={}", event.docName(), e);
        }
    }
}
