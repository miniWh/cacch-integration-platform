package com.cacch.integration.common.constant.ihr;

/**
 * IHR 开放平台各接口 PATH 常量类
 *
 * <p>纯接口路径常量，按三维度拆分规范独立成类；所有值均为相对路径，
 * 实际请求 URL 由调用方拼接 {@link com.cacch.integration.common.config.ihr.IhrProperties#getBaseUrl()}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class IhrPathConstants {

    private IhrPathConstants() {
    }

    /**
     * 获取员工 ID 清单
     */
    public static final String STAFF_IDS_LIST_PATH = "/openapi/thirdparty/api/staff/v1/staffs/ids";

    /**
     * 获取员工基本信息
     */
    public static final String STAFF_BASIC_PATH = "/openapi/thirdparty/api/staff/v1/staffs/%s/basic";

    /**
     * 获取员工信息详情 V2
     */
    public static final String STAFF_DETAIL_V2_PATH = "/openapi/thirdparty/api/staff/v1/staffs/%s/superiors/detail";

    /**
     * 修改员工基础信息
     */
    public static final String STAFF_UPDATE_BASIC_PATH = "/openapi/thirdparty/api/v1/staff/%s";

    /**
     * 创建教育经历 v2（支持 flexAttributes / 附件）
     */
    public static final String STAFF_EDUCATION_CREATE_V2_PATH = "/openapi/thirdparty/api/staff/v1/educations/create";

    /**
     * 获取当日新增员工 ID 清单
     */
    public static final String STAFF_ADDITIONS_PATH = "/openapi/thirdparty/api/staff/v1/staffs/additions";

    /**
     * 获取当日更新员工 ID 清单 V2
     */
    public static final String STAFF_MODIFICATIONS_PATH = "/openapi/thirdparty/api/staff/v2/staffs/modifications";

    /**
     * 获取部门清单 v3 — 组织架构/部门
     */
    public static final String ORG_SEARCH_DEPARTMENT_PATH = "/openapi/thirdparty/api/org/v1/organizations/search";

    /**
     * 获取部门详情 — 组织架构/部门
     */
    public static final String ORG_DEPARTMENT_DETAIL_PATH = "/openapi/thirdparty/api/org/v1/organizations/code/%s";

    /**
     * 根据部门 id 集合获取部门详情
     */
    public static final String ORG_DEPARTMENT_LIST_BY_IDS_PATH = "/openapi/thirdparty/api/org/v1/organizations/list";

    /**
     * 根据职位 id 获取职位清单
     */
    public static final String ORG_POSITION_LIST_BY_IDS_PATH = "/openapi/thirdparty/api/org/v1/organizations/positionIds";

    /**
     * 获取职级清单 — 组织架构/职务/职级（无请求参数，无分页，一次返回全量）
     */
    public static final String ORG_POSITION_GRADE_LIST_PATH = "/openapi/thirdparty/api/org/v1/organizations/positiongrades";

    /**
     * 获取职务清单 — 组织架构/职务（无请求参数，无分页，一次返回全量）
     */
    public static final String ORG_JOB_TITLE_LIST_PATH = "/openapi/thirdparty/api/org/v1/organizations/jobTitles";
}
