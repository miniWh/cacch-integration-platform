package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmEmpDispatchLogConstants;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 人员事件分发告警器 — 分发轮次异常时通过自建应用消息通知
 *
 * <p>接收人走 {@code wecom.message.default-users}；推送异常只记录 ERROR 日志，不影响主流程。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MdmEmpDispatchAlerter {

    private static final String BIZ = MdmEmpDispatchLogConstants.LOG_BIZ;

    private static final String MSG_BIZ = "人员事件分发";

    private static final String MSG_TYPE_MARKDOWN = "markdown";

    private static final String TITLE = "### 人员事件分发轮次异常";

    private final IWeComMessageManager weComMessageManager;

    /**
     * 投递失败告警
     *
     * @param delivery 投递明细
     * @param error    失败原因
     */
    public void alertDeliveryFailure(MdmEmpEventDeliveryDO delivery, String error) {
        String content = String.join("\n",
                TITLE,
                "> 任务：人员变更推送企微通讯录",
                "> 人员主档ID：" + (delivery == null ? "空" : delivery.getEmpId()),
                "> 事件类型：" + (delivery == null ? "空" : delivery.getEventType()),
                "> 处理结论：本条标记失败, 人工确认后可通过 requeue 重试",
                "> 失败原因：" + (error == null || error.isEmpty() ? "空" : error));
        try {
            weComMessageManager.sendMessage(null, MSG_BIZ, MSG_TYPE_MARKDOWN, content);
            log.info("【{}】投递失败告警已推送, deliveryId={}", BIZ, delivery == null ? null : delivery.getId());
        } catch (Exception e) {
            log.error("【{}】投递失败告警推送异常", BIZ, e);
        }
    }

    /**
     * 分发轮次异常告警
     *
     * @param cause 异常
     */
    public void alertRoundFailure(Throwable cause) {
        String content = String.join("\n",
                TITLE,
                "> 任务：生成待人工核对的人员事件投递明细",
                "> 处理结论：本轮已中断, 下一轮自动重试",
                "> 异常原因：" + (cause == null || cause.getMessage() == null ? "空" : cause.getMessage()));
        try {
            weComMessageManager.sendMessage(null, MSG_BIZ, MSG_TYPE_MARKDOWN, content);
            log.info("【{}】轮次异常告警已推送", BIZ);
        } catch (Exception e) {
            log.error("【{}】轮次异常告警推送异常", BIZ, e);
        }
    }
}
