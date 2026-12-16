package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmPositionAlertConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionLogConstants;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import org.springframework.stereotype.Component;

/**
 * 岗位主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>文案结构与发送兜底由 {@link AbstractMdmSyncAlerter} 固化，本类只绑定岗位域的
 * 日志前缀、阶段文案与长度上限。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class MdmPositionSyncAlerter extends AbstractMdmSyncAlerter {

    /**
     * 岗位域告警配置
     */
    private static final AlertProfile PROFILE = new AlertProfile(
            MdmPositionLogConstants.LOG_BIZ,
            MdmPositionAlertConstants.STAGE_SOURCE_FETCH,
            MdmPositionAlertConstants.STAGE_INGEST,
            MdmPositionAlertConstants.STAGE_DISABLE,
            MdmPositionAlertConstants.STAGE_VERIFY,
            MdmPositionAlertConstants.ALERT_SAMPLE_LIMIT,
            MdmPositionAlertConstants.ALERT_CONTENT_MAX_LENGTH,
            MdmPositionAlertConstants.ALERT_REASON_MAX_LENGTH,
            MdmPositionAlertConstants.ALERT_TRUNCATED_SUFFIX);

    /**
     * 构造器注入企微消息 Manager
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    public MdmPositionSyncAlerter(IWeComMessageManager weComMessageManager) {
        super(weComMessageManager);
    }

    @Override
    protected AlertProfile profile() {
        return PROFILE;
    }
}
