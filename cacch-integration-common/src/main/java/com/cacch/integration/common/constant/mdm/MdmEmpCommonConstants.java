package com.cacch.integration.common.constant.mdm;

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
}
