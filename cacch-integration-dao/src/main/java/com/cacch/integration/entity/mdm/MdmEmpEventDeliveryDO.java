package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 人员变更事件投递明细 DO —— 映射 PG 表 {@code mdm_emp_event_delivery}
 *
 * <p>一条人员事件对每个启用的下游系统各生成一条明细；当前只生成拟推送参数
 * （{@code request_body}）供人工核对，不调用下游接口。核对通过置 {@code PROCESSED}，
 * 不通过置 {@code FAILED}（终态，人工重置后可重新核对）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_emp_event_delivery")
public class MdmEmpEventDeliveryDO extends BaseDO {

    /**
     * 关联 mdm_emp_event.event_id（事件幂等键）
     */
    private String eventId;

    /**
     * 关联 mdm_emp.id
     */
    private Long empId;

    /**
     * 下游系统编码（如 WECOM）
     */
    private String targetSysCode;

    /**
     * 事件类型（HIRE / LEAVE / REHIRE / TRANSFER / UPDATE），冗余用于排序
     */
    private String eventType;

    /**
     * 投递状态（PENDING / PROCESSING / PROCESSED / FAILED）
     */
    private String status;

    /**
     * 累计失败次数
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
     * 拟推送参数（JSONB 文本，不含凭证；userid 取工号）
     */
    private String requestBody;

    /**
     * 下游接口响应参数（JSONB 文本，当前不调用接口，观察期为空）
     */
    private String responseBody;
}
