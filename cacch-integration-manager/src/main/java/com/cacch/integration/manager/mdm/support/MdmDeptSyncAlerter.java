package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmDeptAlertConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptLogConstants;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import org.springframework.stereotype.Component;

/**
 * 部门主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>文案结构与发送兜底由 {@link AbstractMdmSyncAlerter} 固化，本类只绑定部门域的
 * 日志前缀、阶段文案与长度上限。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class MdmDeptSyncAlerter extends AbstractMdmSyncAlerter {

    /**
     * 部门域告警配置
     */
    private static final AlertProfile PROFILE = new AlertProfile(
            MdmDeptLogConstants.LOG_BIZ,
            MdmDeptAlertConstants.STAGE_SOURCE_FETCH,
            MdmDeptAlertConstants.STAGE_INGEST,
            MdmDeptAlertConstants.STAGE_DISABLE,
            MdmDeptAlertConstants.STAGE_VERIFY,
            MdmDeptAlertConstants.ALERT_SAMPLE_LIMIT,
            MdmDeptAlertConstants.ALERT_CONTENT_MAX_LENGTH,
            MdmDeptAlertConstants.ALERT_REASON_MAX_LENGTH,
            MdmDeptAlertConstants.ALERT_TRUNCATED_SUFFIX);

    /**
     * 构造器注入企微消息 Manager
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    public MdmDeptSyncAlerter(IWeComMessageManager weComMessageManager) {
        super(weComMessageManager);
    }

    @Override
    protected AlertProfile profile() {
        return PROFILE;
    }
}
