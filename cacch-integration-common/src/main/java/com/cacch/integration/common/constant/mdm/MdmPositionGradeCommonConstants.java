package com.cacch.integration.common.constant.mdm;

/**
 * 职级主数据（MDM）职级子域 —— 职级特有业务参数常量
 *
 * <p>仅承载职级子域特有的字典值；来源系统编码、批次号工具等跨子域公共内容
 * 见 {@link MdmCommonConstants}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmPositionGradeCommonConstants {

    private MdmPositionGradeCommonConstants() {
    }

    /**
     * 源系统实体类型：职级（src_ref 映射用）
     */
    public static final String SRC_ENTITY_TYPE_POSITION_GRADE = "POSITION_GRADE";

    /**
     * 职级启用状态
     */
    public static final String GRADE_STATUS_ENABLE = "ENABLE";

    /**
     * 职级停用状态
     */
    public static final String GRADE_STATUS_DISABLED = "DISABLE";
}
