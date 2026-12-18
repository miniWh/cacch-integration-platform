package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 部门下游实体映射 DO —— 映射 PG 表 {@code mdm_dept_target_ref}
 *
 * <p>方向与 {@code mdm_dept_src_ref} 相反：本表表达「主数据 → 下游系统实体 ID」，
 * 用于幂等推送（已有映射走更新 / 删除，无映射才创建）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_dept_target_ref")
public class MdmDeptTargetRefDO extends BaseDO {

    /**
     * 关联 mdm_dept.id
     */
    private Long deptId;

    /**
     * 下游系统编码（如 WECOM）
     */
    private String targetSysCode;

    /**
     * 下游系统实体 ID（如企微部门 id）
     */
    private String targetEntityId;
}
