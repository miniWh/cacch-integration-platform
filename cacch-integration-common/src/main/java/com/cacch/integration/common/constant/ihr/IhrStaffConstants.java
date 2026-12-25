package com.cacch.integration.common.constant.ihr;

/**
 * IHR 员工域专有常量类
 *
 * <p>承载员工域各接口共享的请求参数枚举、默认值等业务参数。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class IhrStaffConstants {

    private IhrStaffConstants() {
    }

    // ==================== 员工状态 ====================

    /**
     * 在职
     */
    public static final String STAFF_STATUS_IN_SERVICE = "IN_SERVICE";
    /**
     * 离职
     */
    public static final String STAFF_STATUS_QUIT = "QUIT";

    // ==================== 最高学历 ====================

    /**
     * 博士
     */
    public static final String HIGHEST_EDUCATION_DOCTOR = "DOCTOR";
    /**
     * 硕士 / MBA / EMBA
     */
    public static final String HIGHEST_EDUCATION_MASTER = "MASTER";
    /**
     * 本科
     */
    public static final String HIGHEST_EDUCATION_UNDER_GRADUATE = "UNDER_GRADUATE";
    /**
     * 大专 / 高职
     */
    public static final String HIGHEST_EDUCATION_JUNIOR = "JUNIOR";
    /**
     * 高中 / 中专 / 中技
     */
    public static final String HIGHEST_EDUCATION_SENIOR_MIDDLE = "SENIOR_MIDDLE";
    /**
     * 初中
     */
    public static final String HIGHEST_EDUCATION_JUNIOR_MIDDLE = "JUNIOR_MIDDLE";
    /**
     * 小学
     */
    public static final String HIGHEST_EDUCATION_PRIMARY_SCHOOL = "PRIMARY_SCHOOL";
    /**
     * 其他
     */
    public static final String HIGHEST_EDUCATION_OTHER = "OTHER";

    // ==================== 上级汇报类型 ====================

    /**
     * 行政汇报（直属领导优先取该类型）
     */
    public static final String REPORT_TO_TYPE_ADMIN = "Enum.Administration";
}
