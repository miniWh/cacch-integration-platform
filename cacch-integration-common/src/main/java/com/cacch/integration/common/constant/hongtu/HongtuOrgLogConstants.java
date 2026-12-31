package com.cacch.integration.common.constant.hongtu;

/**
 * 鸿图（旷视）组织模块日志常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HongtuOrgLogConstants {

    private HongtuOrgLogConstants() {
    }

    /**
     * 日志业务标识
     */
    public static final String LOG_BIZ = "Hongtu";

    /**
     * 操作标识：查询组织树
     */
    public static final String ACTION_ORG_TREE_QUERY = "查询组织树";

    /**
     * 构造日志操作标识
     *
     * @param action 操作描述
     * @return 日志操作标识
     */
    public static String buildAction(String action) {
        return action;
    }
}
