package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 部门变更事件投递明细 DO —— 映射 PG 表 {@code mdm_dept_event_delivery}
 *
 * <p>一条部门事件对每个启用的下游系统各生成一条投递记录，状态机与重试互相独立，
 * 保证某一下游故障不阻塞其他下游。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_dept_event_delivery")
public class MdmDeptEventDeliveryDO extends BaseDO {

    /**
     * 关联 mdm_dept_event.event_id（事件幂等键）
     */
    private String eventId;

    /**
     * 关联 mdm_dept.id
     */
    private Long deptId;

    /**
     * 下游系统编码（如 WECOM）
     */
    private String targetSysCode;

    /**
     * 事件类型（CREATE / UPDATE / DISABLE），冗余用于认领排序
     */
    private String eventType;

    /**
     * 投递状态（PENDING / PROCESSING / PROCESSED / FAILED）
     */
    private String status;

    /**
     * 累计重试次数
     */
    private Integer retryCount;

    /**
     * 最近一次失败原因
     */
    private String lastError;

    /**
     * 最近一次失败通知时间（用于推送去重，允许回退为 NULL）
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime lastAlertAt;

    /**
     * 下游接口请求参数（JSONB 文本，不含凭证）
     */
    private String requestBody;

    /**
     * 下游接口响应参数（JSONB 文本，观察期为空）
     */
    private String responseBody;
}
