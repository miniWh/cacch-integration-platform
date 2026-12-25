package com.cacch.integration.common.constant.mdm;

/**
 * 人员事件分发常量 —— 下游系统标识、投递状态、拟执行动作与阈值
 *
 * <p>对应表 {@code mdm_emp_event_delivery} 与 {@code mdm_emp_target_ref}。
 * 当前只生成「待人工核对」的推送参数，不调用下游接口。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class MdmEmpDispatchConstants {

    private MdmEmpDispatchConstants() {
    }

    // ==================== 下游系统标识（target_sys_code） ====================

    /**
     * 企业微信通讯录
     */
    public static final String TARGET_SYS_WECOM = "WECOM";

    // ==================== 投递状态（mdm_emp_event_delivery.status） ====================

    /**
     * 待核对：唯一可被人工确认或驳回的初始状态
     */
    public static final String DELIVERY_STATUS_PENDING = "PENDING";

    // ==================== 拟执行动作（request_body.action） ====================

    /**
     * 创建下游成员
     */
    public static final String ACTION_CREATE = "CREATE";

    /**
     * 更新下游成员
     */
    public static final String ACTION_UPDATE = "UPDATE";

    /**
     * 删除下游成员
     */
    public static final String ACTION_DELETE = "DELETE";

    // ==================== 企微成员参数取值（对齐 ESB 人员同步脚本） ====================

    /**
     * 离职时推送的职位名称（ESB：position 固定为「已离职」）
     */
    public static final String POSITION_LEFT = "已离职";

    /**
     * 企微性别编码：男
     */
    public static final String GENDER_CODE_MALE = "1";

    /**
     * 企微性别编码：女
     */
    public static final String GENDER_CODE_FEMALE = "2";

    /**
     * 企微成员启用状态：启用
     */
    public static final int ENABLE_ON = 1;

    /**
     * 企微成员启用状态：停用
     */
    public static final int ENABLE_OFF = 0;

    /**
     * iHR 员工状态：离职
     */
    public static final String STAFF_STATUS_QUIT = "QUIT";

    /**
     * iHR 上级类型：行政汇报（优先作为企微直属领导）
     */
    public static final String REPORT_TO_TYPE_ADMIN = "Enum.Administration";

    // ==================== 批次与阈值 ====================

    /**
     * 默认单轮分发事件条数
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
}
