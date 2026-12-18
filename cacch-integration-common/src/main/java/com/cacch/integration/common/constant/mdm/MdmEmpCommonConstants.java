package com.cacch.integration.common.constant.mdm;

import java.time.LocalDate;

/**
 * 人员主数据（MDM）人员子域 —— 人员特有业务参数常量
 *
 * <p>仅承载人员子域特有的字典值；来源系统编码、批次号工具等跨子域公共内容
 * 见 {@link MdmCommonConstants}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmEmpCommonConstants {

    private MdmEmpCommonConstants() {
    }

    /**
     * 数据质量标识：正常（允许发布变更事件）
     */
    public static final int DQ_FLAG_NORMAL = 0;

    /**
     * 数据质量标识：存在质量问题（停发变更事件，等待人工修正）
     */
    public static final int DQ_FLAG_ABNORMAL = 1;

    /**
     * 数据质量问题告警样例条数上限
     */
    public static final int DQ_SAMPLE_LIMIT = 5;

    /**
     * 质量告警豁免阈值：离职日期早于该日（不含当日）的历史离职人员不再计入停发事件告警
     *
     * <p>该类人员历史档案不再补全、也不再向下游发布事件，但其 {@code dq_flag} 仍保持 1
     * （继续停发事件），仅从告警统计与样例中排除，避免每轮重复告警。</p>
     */
    public static final LocalDate DQ_ALERT_EXEMPT_QUIT_BEFORE = LocalDate.of(2024, 1, 31);
}
