package com.cacch.integration.common.constant.wecom;

/**
 * 企微通讯录部门接口路径常量
 *
 * <p>仅维护 PATH，不包含业务参数与凭证。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComDeptPathConstants {

    private WeComDeptPathConstants() {
    }

    /**
     * 通讯录部门接口根路径
     */
    private static final String DEPARTMENT_BASE = "https://qyapi.weixin.qq.com/cgi-bin/department";

    /**
     * 创建部门（POST，access_token 占位）
     */
    public static final String DEPARTMENT_CREATE = DEPARTMENT_BASE + "/create?access_token=%s";

    /**
     * 更新部门（POST，access_token 占位）
     */
    public static final String DEPARTMENT_UPDATE = DEPARTMENT_BASE + "/update?access_token=%s";

    /**
     * 删除部门（GET，access_token 与部门 id 占位）
     */
    public static final String DEPARTMENT_DELETE = DEPARTMENT_BASE + "/delete?access_token=%s&id=%d";

    /**
     * 获取子部门 ID 列表（GET，access_token 占位；不传 id 返回全量组织架构）
     */
    public static final String DEPARTMENT_SIMPLE_LIST = DEPARTMENT_BASE + "/simplelist?access_token=%s";

    /**
     * 获取指定部门的子部门 ID 列表（GET，access_token 与父部门 id 占位）
     */
    public static final String DEPARTMENT_SIMPLE_LIST_BY_ID = DEPARTMENT_BASE + "/simplelist?access_token=%s&id=%d";

    /**
     * 获取单个部门详情（GET，access_token 与部门 id 占位）
     */
    public static final String DEPARTMENT_GET = DEPARTMENT_BASE + "/get?access_token=%s&id=%d";
}
