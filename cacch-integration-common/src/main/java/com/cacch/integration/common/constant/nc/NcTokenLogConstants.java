package com.cacch.integration.common.constant.nc;

/**
 * 用友 NC Token 模块日志常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class NcTokenLogConstants {

    private NcTokenLogConstants() {
    }

    /**
     * 日志业务标识
     */
    public static final String LOG_BIZ = "NcToken业务";

    /**
     * 操作标识：获取 Token
     */
    public static final String ACTION_GET_TOKEN = "获取Token";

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
