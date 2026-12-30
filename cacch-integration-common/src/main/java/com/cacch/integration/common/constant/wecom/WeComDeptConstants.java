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
     * iHR 侧根部门 ID（其上级在 iHR 中用 -1 或 0 表示）
     */
    public static final long IHR_ROOT_DEPT_ID = 0L;

    /**
     * 企微通讯录根部门 ID
     */
    public static final long WECOM_ROOT_DEPT_ID = 1L;

    /**
     * 部门状态冲突错误码集合 —— 按调用动作语义自愈切换
     *
     * <p>新增命中按「部门已存在」转更新；更新命中按「部门不存在」转新增；
     * 删除命中按「部门已不存在」视为成功。实测 60003 返回 department not found，
     * 60123 为官方「部门不存在」，两者一并纳入。</p>
     */
    public static final Set<Integer> DEPT_STATE_CONFLICT_CODES = Set.of(
            60003,
            60123
    );

    /**
     * 业务失败错误码集合 —— 命中且无法自愈时表示重试无意义，需人工介入
     *
     * <p>其余错误码（含未登记的新码、系统繁忙、频率超限、token 失效、
     * 上级部门不存在等）按暂时性失败处理。</p>
     */
    public static final Set<Integer> BIZ_ERROR_CODES = Set.of(
            // 不合法的 secret
            40001,
            // 不合法的凭证类型
            40056,
            // 部门名称已存在（实测更新场景返回 department not found，见 DEPT_STATE_CONFLICT_CODES）
            60003,
            // 不允许删除含有子部门的部门
            60005,
            // 不允许删除含有成员的部门
            60006,
            // 部门不存在
            60123,
            // 同一父部门下已存在同名部门，需人工确认企微真实部门 ID
            60008
    );
}
