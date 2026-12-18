package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 部门事件分发告警器 — 单条投递失败时通过自建应用消息通知
 *
 * <p>接收人走 {@code wecom.message.default-users}；推送异常只记录 ERROR 日志，不影响投递主流程。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MdmDeptDispatchAlerter {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    private static final String MSG_BIZ = "部门事件分发";

    private static final String MSG_TYPE_MARKDOWN = "markdown";

    private static final String TITLE = "### 部门事件下游投递失败";

    private final IWeComMessageManager weComMessageManager;

    /**
     * 单条投递失败告警
     *
     * @param delivery  投递明细
     * @param deptName  部门名称
     * @param retryable 是否可重试
     * @param reason    失败原因
     */
    public void alertDeliveryFailure(MdmDeptEventDeliveryDO delivery, String deptName,
                                     boolean retryable, String reason) {
        String content = buildContent(delivery, deptName, retryable, reason);
        try {
            weComMessageManager.sendMessage(null, MSG_BIZ, MSG_TYPE_MARKDOWN, content);
            log.info("【{}】失败告警已推送, deliveryId={}, 下游={}",
                    BIZ, delivery.getId(), delivery.getTargetSysCode());
        } catch (Exception e) {
            log.error("【{}】失败告警推送异常, deliveryId={}, 下游={}",
                    BIZ, delivery.getId(), delivery.getTargetSysCode(), e);
        }
    }

    /**
     * 组装 markdown 告警正文
     *
     * @param delivery  投递明细
     * @param deptName  部门名称
     * @param retryable 是否可重试
     * @param reason    失败原因
     * @return 告警正文
     */
    private String buildContent(MdmDeptEventDeliveryDO delivery, String deptName,
                                boolean retryable, String reason) {
        String deptText = StringUtils.hasText(deptName) ? deptName : "deptId=" + delivery.getDeptId();
        return String.join("\n",
                TITLE,
                "> 部门：" + deptText,
                "> 下游：" + delivery.getTargetSysCode(),
                "> 事件类型：" + delivery.getEventType(),
                "> 重试次数：" + (delivery.getRetryCount() == null ? 0 : delivery.getRetryCount()),
                "> 处理结论：" + (retryable ? "待下一轮重试" : "已标记失败, 待人工介入"),
                "> 失败原因：" + (reason == null ? "空" : reason));
    }
}
