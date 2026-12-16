package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import org.springframework.stereotype.Component;

/**
 * 职级主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>告警文案结构与发送兜底由 {@link AbstractMdmSyncAlerter} 固化，本类只绑定职级域日志前缀。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class MdmPositionGradeSyncAlerter extends AbstractMdmSyncAlerter {

    /**
     * 构造器注入企微消息 Manager，并绑定职级域日志前缀
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    public MdmPositionGradeSyncAlerter(IWeComMessageManager weComMessageManager) {
        super(weComMessageManager, MdmPositionGradeLogConstants.LOG_BIZ);
    }
}
