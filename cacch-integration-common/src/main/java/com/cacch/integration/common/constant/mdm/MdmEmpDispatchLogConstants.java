package com.cacch.integration.common.constant.mdm;

/**
 * 人员事件分发日志常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmEmpDispatchLogConstants {

    private MdmEmpDispatchLogConstants() {
    }

    /**
     * 日志业务域前缀
     */
    public static final String LOG_BIZ = "人员事件分发";

    /**
     * 构造统一日志动作前缀
     *
     * @param action 具体动作描述
     * @return 形如「【人员事件分发】生成待核对明细」的动作文本
     */
    public static String buildAction(String action) {
        return "【" + LOG_BIZ + "】" + action;
    }
}
