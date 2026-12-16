package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmJobTitleAlertConstants;
import com.cacch.integration.common.constant.mdm.MdmJobTitleLogConstants;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import org.springframework.stereotype.Component;

/**
 * 职务主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>文案结构与发送兜底由 {@link AbstractMdmSyncAlerter} 固化，本类只绑定职务域的
 * 日志前缀、阶段文案与长度上限。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class MdmJobTitleSyncAlerter extends AbstractMdmSyncAlerter {

    /**
     * 职务域告警配置
     */
    private static final AlertProfile PROFILE = new AlertProfile(
            MdmJobTitleLogConstants.LOG_BIZ,
            MdmJobTitleAlertConstants.STAGE_SOURCE_FETCH,
            MdmJobTitleAlertConstants.STAGE_INGEST,
            MdmJobTitleAlertConstants.STAGE_DISABLE,
            MdmJobTitleAlertConstants.STAGE_VERIFY,
            MdmJobTitleAlertConstants.ALERT_SAMPLE_LIMIT,
            MdmJobTitleAlertConstants.ALERT_CONTENT_MAX_LENGTH,
            MdmJobTitleAlertConstants.ALERT_REASON_MAX_LENGTH,
            MdmJobTitleAlertConstants.ALERT_TRUNCATED_SUFFIX);

    /**
     * 构造器注入企微消息 Manager
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    public MdmJobTitleSyncAlerter(IWeComMessageManager weComMessageManager) {
        super(weComMessageManager);
    }

    @Override
    protected AlertProfile profile() {
        return PROFILE;
    }
}
