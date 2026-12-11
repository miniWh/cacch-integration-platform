package com.cacch.integration.manager.heart.flow;

import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import com.cacch.integration.common.event.heart.HeartMailParseFailedEvent;
import com.cacch.integration.common.event.heart.HeartMailSaveFailedEvent;
import com.cacch.integration.common.event.heart.HeartPoBlockedEvent;
import com.cacch.integration.common.event.heart.HeartPoPdCodeResolveFailedEvent;
import com.cacch.integration.common.event.heart.HeartPoSheetWriteFailedEvent;
import com.cacch.integration.common.event.heart.HeartPoValidateFailedEvent;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Heart 流程告警监听器
 *
 * <p>统一消费 Service 层发布的失败事件与建单阻断事件，转换为企微告警，
 * 使 Service 不直接依赖告警通道。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeartFlowAlertListener {

    private static final String LOG_BIZ = HeartOrderLogConstants.LOG_BIZ;

    private final IWeComWebhookManager weComWebhookManager;

    /**
     * 邮件入库失败告警
     *
     * @param event 入库失败事件
     */
    @EventListener
    public void onMailSaveFailed(HeartMailSaveFailedEvent event) {
        send(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_MAIL_SAVE_FAILED)
                .subject(event.mailKey())
                .context("邮件主题: " + event.subject())
                .errorMessage(event.reason())
                .dedupId(event.roundId() + ":" + event.mailKey())
                .build());
    }

    /**
     * 邮件解析失败告警
     *
     * @param event 解析失败事件
     */
    @EventListener
    public void onMailParseFailed(HeartMailParseFailedEvent event) {
        send(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_MAIL_PARSE_FAILED)
                .subject(event.mailKey())
                .context("邮件主题: " + event.subject())
                .errorMessage(event.reason())
                .dedupId(event.roundId() + ":" + event.mailKey())
                .build());
    }

    /**
     * PO 建单阻断告警（转人工 / 建单失败）
     *
     * @param event PO 阻断事件
     */
    @EventListener
    public void onPoBlocked(HeartPoBlockedEvent event) {
        WebhookAlertEnum type = event.manualReview()
                ? WebhookAlertEnum.HEART_PO_MANUAL_REVIEW
                : WebhookAlertEnum.HEART_PO_CREATE_FAILED;
        send(WebhookAlertCommand.builder(type)
                .subject(event.poNo())
                .context("CAC PO: " + event.cacPoNo())
                .errorMessage(event.message())
                .dedupId(event.roundId() + ":" + event.poNo())
                .build());
    }

    /**
     * 单条 PO 校验异常告警
     *
     * @param event 校验异常事件
     */
    @EventListener
    public void onPoValidateFailed(HeartPoValidateFailedEvent event) {
        send(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_PO_FLOW_TASK)
                .subject(event.poNo())
                .context("PO 规则校验")
                .errorMessage(event.reason())
                .dedupId(event.roundId() + ":" + event.poNo())
                .build());
    }

    /**
     * 待建订单表格回写失败告警
     *
     * @param event 表格回写失败事件
     */
    @EventListener
    public void onPoSheetWriteFailed(HeartPoSheetWriteFailedEvent event) {
        send(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_PO_SHEET_WRITE_FAILED)
                .subject(event.poNo() == null ? event.stage() : event.poNo())
                .context("失败阶段: " + event.stage())
                .errorMessage(event.reason())
                .dedupId(event.roundId() + ":" + event.stage() + ":" + event.poNo())
                .build());
    }

    /**
     * PO 物料编码解析失败告警
     *
     * @param event 物料编码解析失败事件
     */
    @EventListener
    public void onPoPdCodeResolveFailed(HeartPoPdCodeResolveFailedEvent event) {
        send(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_PO_PD_CODE_RESOLVE_FAILED)
                .subject(event.poNo())
                .context("CRM 商品查询")
                .errorMessage(event.reason())
                .dedupId(event.poNo())
                .build());
    }

    /**
     * 发送告警并兜底异常
     *
     * <p>告警通道异常不得影响业务主流程，仅记录 ERROR 日志。</p>
     *
     * @param command 告警命令
     */
    private void send(WebhookAlertCommand command) {
        try {
            weComWebhookManager.sendAlert(command);
        } catch (Exception e) {
            log.error("【{}】告警发送失败, dedupId={}", LOG_BIZ, command.getDedupId(), e);
        }
    }
}
