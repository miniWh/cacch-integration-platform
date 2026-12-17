package com.cacch.integration.common.constant.mdm;

/**
 * 部门主数据（MDM）部门子域 —— 部门特有业务参数常量
 *
 * <p>仅承载部门子域特有的字典值；来源系统编码、批次号工具等跨子域公共内容
 * 见 {@link MdmCommonConstants}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmDeptCommonConstants {

    private MdmDeptCommonConstants() {
    }

    /**
     * 源系统实体类型：部门（src_ref 映射用）
     */
    public static final String SRC_ENTITY_TYPE_DEPT = "DEPT";

    /**
     * 部门启用状态
     */
    public static final String DEPT_STATUS_ENABLED = "ENABLE";

    /**
     * 部门停用状态
     */
    public static final String DEPT_STATUS_DISABLED = "DISABLE";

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
     * iHR 根部门ID（该部门无部门编码属正常，整体跳过质量校验）
     */
    public static final String IHR_ROOT_DEPT_ID = "0";
}
