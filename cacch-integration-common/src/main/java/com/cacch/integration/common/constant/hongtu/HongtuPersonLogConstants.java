package com.cacch.integration.common.constant.hongtu;

/**
 * 鸿图（旷视）人员模块日志常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HongtuPersonLogConstants {

    private HongtuPersonLogConstants() {
    }

    /**
     * 日志业务标识
     */
    public static final String LOG_BIZ = "Hongtu";

    /**
     * 操作标识：根据 uuid 返回人员信息
     */
    public static final String ACTION_PERSON_QUERY = "根据uuid查询人员信息";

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
