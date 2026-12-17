package com.cacch.integration.common.constant.mdm;

/**
 * MDM 主数据同步告警文案常量 —— 部门 / 岗位 / 职级 / 职务共用
 *
 * <p>告警文案结构（批次号 + 阶段 + 明细行）跨子域一致，故阶段文案与长度上限统一收敛于此，
 * 避免各子域重复维护相同字面量；子域差异仅体现在日志前缀 {@code {域}LogConstants.LOG_BIZ}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmSyncAlertConstants {

    private MdmSyncAlertConstants() {
    }

    /**
     * 告警阶段：源系统拉取
     */
    public static final String STAGE_SOURCE_FETCH = "源系统拉取";

    /**
     * 告警阶段：逐条落库
     */
    public static final String STAGE_INGEST = "逐条落库";

    /**
     * 告警阶段：停用比对
     */
    public static final String STAGE_DISABLE = "停用比对";

    /**
     * 告警阶段：一致性核对
     */
    public static final String STAGE_VERIFY = "一致性核对";

    /**
     * 告警阶段：引用回填
     */
    public static final String STAGE_BACKFILL = "引用回填";

    /**
     * 告警阶段：质量门禁
     */
    public static final String STAGE_DQ_GATE = "质量门禁";

    /**
     * 告警正文中失败样例的最大条数
     */
    public static final int ALERT_SAMPLE_LIMIT = 5;

    /**
     * 告警正文最大长度（企微文本消息上限 2048 字节，预留环境与业务前缀空间）
     */
    public static final int ALERT_CONTENT_MAX_LENGTH = 1000;

    /**
     * 告警正文中单条原因最大长度
     */
    public static final int ALERT_REASON_MAX_LENGTH = 200;

    /**
     * 告警正文截断后缀
     */
    public static final String ALERT_TRUNCATED_SUFFIX = "…(已截断)";
}
