package com.cacch.integration.common.constant.mdm;

/**
 * 职务主数据（MDM）职务子域 —— 职务特有业务参数常量
 *
 * <p>仅承载职务子域特有的字典值；来源系统编码、批次号工具等跨子域公共内容
 * 见 {@link MdmCommonConstants}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmJobTitleCommonConstants {

    private MdmJobTitleCommonConstants() {
    }

    /**
     * 源系统实体类型：职务（src_ref 映射用）
     */
    public static final String SRC_ENTITY_TYPE_JOB_TITLE = "JOB_TITLE";

    /**
     * 职务启用状态
     */
    public static final String JOB_TITLE_STATUS_ENABLE = "ENABLE";

    /**
     * 职务停用状态
     */
    public static final String JOB_TITLE_STATUS_DISABLED = "DISABLE";
}
