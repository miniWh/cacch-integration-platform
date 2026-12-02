package com.cacch.integration.common.constant.nc;

/**
 * 用友 NC 视图查询模块日志常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class NcViewQueryLogConstants {

    private NcViewQueryLogConstants() {
    }

    /**
     * 日志业务标识
     */
    public static final String LOG_BIZ = "Nc视图查询";

    /**
     * 操作标识：查询视图数据
     */
    public static final String ACTION_QUERY = "查询视图数据";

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
