package com.cacch.integration.common.constant.wecom;

import java.util.Set;

/**
 * 企微通讯录部门业务常量 —— 根部门、字段长度限制、错误码分类
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComDeptConstants {

    private WeComDeptConstants() {
    }

    /**
     * 企微通讯录根部门 ID
     */
    public static final long ROOT_DEPT_ID = 1L;

    /**
     * iHR 根部门的上级部门 ID 约定值，命中时按企微根部门处理
     */
    public static final String IHR_ROOT_PARENT_ID = "0";

    /**
     * 企微部门名称最大长度（字符）
     */
    public static final int DEPT_NAME_MAX_LENGTH = 32;

    /**
     * 企微部门排序默认值（接口要求 order 必须为正整数）
     */
    public static final long DEFAULT_ORDER = 1L;

    /**
     * 业务失败错误码集合 —— 命中表示重试无意义，需人工介入
     *
     * <p>其余错误码（含未登记的新码、系统繁忙、频率超限、token 失效、
     * 上级部门不存在等）一律按可重试处理。</p>
     */
    public static final Set<Integer> BIZ_ERROR_CODES = Set.of(
            // 不合法的 secret
            40001,
            // 不合法的凭证类型
            40056,
            // 部门名称已存在
            60003,
            // 不允许删除含有子部门的部门
            60005,
            // 不允许删除含有成员的部门
            60006,
            // 部门不存在
            60123
    );
}
