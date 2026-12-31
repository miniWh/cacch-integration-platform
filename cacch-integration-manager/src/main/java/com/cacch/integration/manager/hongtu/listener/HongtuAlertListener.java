package com.cacch.integration.manager.hongtu.listener;

import com.cacch.integration.common.constant.hongtu.HongtuOrgLogConstants;
import com.cacch.integration.common.constant.hongtu.HongtuPersonLogConstants;
import com.cacch.integration.common.event.hongtu.HongtuOrgTreeQueryFailedEvent;
import com.cacch.integration.common.event.hongtu.HongtuPersonQueryFailedEvent;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 鸿图（旷视）告警监听器
 *
 * <p>监听人员查询失败事件，统一经企微自建应用消息推送预警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HongtuAlertListener {

    /**
     * 应用消息格式：markdown
     */
    private static final String MSG_TYPE_MARKDOWN = "markdown";

    /**
     * 应用消息业务标识
     */
    private static final String MSG_BIZ = "鸿图";

    private final IWeComMessageManager weComMessageManager;

    /**
     * 人员查询失败告警
     *
     * @param event 查询失败事件
     */
    @EventListener
    public void onPersonQueryFailed(HongtuPersonQueryFailedEvent event) {
        String content = "> 人员uuid：" + event.uuid()
                + "\n> 处理结论：本次人员查询失败，请人工确认"
                + "\n> 异常原因：" + event.reason();
        try {
            // 接收人传 null：使用 wecom.message.default-users
            weComMessageManager.sendMessage(null, MSG_BIZ, MSG_TYPE_MARKDOWN, content);
            log.info("【{}】人员查询失败告警已推送, uuid={}", HongtuPersonLogConstants.LOG_BIZ, event.uuid());
        } catch (Exception e) {
            log.error("【{}】人员查询失败告警推送异常, uuid={}", HongtuPersonLogConstants.LOG_BIZ, event.uuid(), e);
        }
    }

    /**
     * 组织树查询失败告警
     *
     * @param event 查询失败事件
     */
    @EventListener
    public void onOrgTreeQueryFailed(HongtuOrgTreeQueryFailedEvent event) {
        String content = "> 机构名：" + (event.orgName() == null ? "全部" : event.orgName())
                + "\n> 处理结论：本次组织树查询失败，请人工确认"
                + "\n> 异常原因：" + event.reason();
        try {
            // 接收人传 null：使用 wecom.message.default-users
            weComMessageManager.sendMessage(null, MSG_BIZ, MSG_TYPE_MARKDOWN, content);
            log.info("【{}】组织树查询失败告警已推送, orgName={}", HongtuOrgLogConstants.LOG_BIZ, event.orgName());
        } catch (Exception e) {
            log.error("【{}】组织树查询失败告警推送异常, orgName={}", HongtuOrgLogConstants.LOG_BIZ, event.orgName(), e);
        }
    }
}
