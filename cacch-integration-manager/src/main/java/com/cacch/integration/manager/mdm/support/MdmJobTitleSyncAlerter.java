package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmJobTitleLogConstants;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import org.springframework.stereotype.Component;

/**
 * 职务主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>告警文案结构与发送兜底由 {@link AbstractMdmSyncAlerter} 固化，本类只绑定职务域日志前缀。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class MdmJobTitleSyncAlerter extends AbstractMdmSyncAlerter {

    /**
     * 构造器注入企微消息 Manager，并绑定职务域日志前缀
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    public MdmJobTitleSyncAlerter(IWeComMessageManager weComMessageManager) {
        super(weComMessageManager, MdmJobTitleLogConstants.LOG_BIZ);
    }
}
