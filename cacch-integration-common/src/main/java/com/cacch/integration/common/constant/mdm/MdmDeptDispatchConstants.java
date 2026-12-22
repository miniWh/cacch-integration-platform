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
     * 待投递（含失败待重试）
     */
    public static final String DELIVERY_STATUS_PENDING = "PENDING";
    /**
     * 已认领，投递中
     */
    public static final String DELIVERY_STATUS_PROCESSING = "PROCESSING";
    /**
     * 投递成功
     */
    public static final String DELIVERY_STATUS_PROCESSED = "PROCESSED";
    /**
     * 业务失败，需人工关注（下一轮仍会被认领重试）
     */
    public static final String DELIVERY_STATUS_FAILED = "FAILED";

    // ==================== 批次与阈值 ====================

    /**
     * 默认单轮认领条数
     */
    public static final int DEFAULT_BATCH_SIZE = 50;
    /**
     * PROCESSING 超时回置阈值（分钟），防止进程崩溃导致事件永久卡死
     */
    public static final int DEFAULT_STALE_MINUTES = 30;
    /**
     * 同一投递失败通知的最小间隔（分钟）
     */
    public static final int DEFAULT_ALERT_INTERVAL_MINUTES = 30;
    /**
     * last_error 最大存储长度
     */
    public static final int MAX_ERROR_LENGTH = 500;
    /**
     * 单条投递最大可重试次数（累加重试次数达到上限后无论是否可重试均置 FAILED 终态）
     */
    public static final int MAX_DELIVERY_RETRY_COUNT = 3;
}
