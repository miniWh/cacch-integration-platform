package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmPositionGradeAlertConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import org.springframework.stereotype.Component;

/**
 * 职级主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>文案结构与发送兜底由 {@link AbstractMdmSyncAlerter} 固化，本类只绑定职级域的
 * 日志前缀、阶段文案与长度上限。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class MdmPositionGradeSyncAlerter extends AbstractMdmSyncAlerter {

    /**
     * 职级域告警配置
     */
    private static final AlertProfile PROFILE = new AlertProfile(
            MdmPositionGradeLogConstants.LOG_BIZ,
            MdmPositionGradeAlertConstants.STAGE_SOURCE_FETCH,
            MdmPositionGradeAlertConstants.STAGE_INGEST,
            MdmPositionGradeAlertConstants.STAGE_DISABLE,
            MdmPositionGradeAlertConstants.STAGE_VERIFY,
            MdmPositionGradeAlertConstants.ALERT_SAMPLE_LIMIT,
            MdmPositionGradeAlertConstants.ALERT_CONTENT_MAX_LENGTH,
            MdmPositionGradeAlertConstants.ALERT_REASON_MAX_LENGTH,
            MdmPositionGradeAlertConstants.ALERT_TRUNCATED_SUFFIX);

    /**
     * 构造器注入企微消息 Manager
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    public MdmPositionGradeSyncAlerter(IWeComMessageManager weComMessageManager) {
        super(weComMessageManager);
    }

    @Override
    protected AlertProfile profile() {
        return PROFILE;
    }
}
