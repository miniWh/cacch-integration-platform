package com.cacch.integration.common.constant.mdm;

/**
 * 部门事件多下游分发常量 —— 下游系统标识、投递状态、批次与阈值
 *
 * <p>对应表 {@code mdm_dept_event_delivery} 与 {@code mdm_dept_target_ref}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmDeptDispatchConstants {

    private MdmDeptDispatchConstants() {
    }

    // ==================== 下游系统标识（target_sys_code） ====================

    /**
     * 企业微信通讯录
     */
    public static final String TARGET_SYS_WECOM = "WECOM";

    // ==================== 投递状态（mdm_dept_event_delivery.status） ====================

    /**
     * 待投递 —— 唯一会被执行的初始状态
     */
    public static final String DELIVERY_STATUS_PENDING = "PENDING";

    // ==================== 批次与阈值 ====================

    /**
     * 默认单轮处理条数
     */
    public static final int DEFAULT_BATCH_SIZE = 50;
    /**
     * 同一投递失败通知的最小间隔（分钟）
     */
    public static final int DEFAULT_ALERT_INTERVAL_MINUTES = 30;
    /**
     * last_error 最大存储长度
     */
    public static final int MAX_ERROR_LENGTH = 500;
    /**
     * 单次 trigger 全量模式的处理上限，防止误触发时无限循环
     */
    public static final int MAX_ITEMS_PER_TRIGGER = 5000;
}
