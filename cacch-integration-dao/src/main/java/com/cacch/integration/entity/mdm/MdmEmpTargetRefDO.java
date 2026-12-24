package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 人员下游实体映射 DO —— 映射 PG 表 {@code mdm_emp_target_ref}
 *
 * <p>记录人员主档在各下游系统中的实体 ID；当前企微成员 userid 取工号 {@code emp_no}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_emp_target_ref")
public class MdmEmpTargetRefDO extends BaseDO {

    /**
     * 关联 mdm_emp.id
     */
    private Long empId;

    /**
     * 下游系统编码（如 WECOM）
     */
    private String targetSysCode;

    /**
     * 下游实体 ID（企微成员 userid，取工号）
     */
    private String targetEntityId;
}
