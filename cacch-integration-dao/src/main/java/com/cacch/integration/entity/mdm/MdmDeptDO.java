package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 部门主数据主档 DO —— 映射 PG 表 {@code mdm_dept}
 *
 * <p>标准公共字段（id/createdAt/updatedAt/isDeleted）继承自 {@link BaseDO}。
 * 主档只存储主数据本体：上级部门与负责人均以主数据侧标识引用，
 * 不保存源系统（iHR）原始编码 / staffId。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_dept")
public class MdmDeptDO extends BaseDO {

    /**
     * 部门编码
     */
    private String deptCode;

    /**
     * 部门名称
     */
    private String deptName;

    /**
     * 上级部门ID（mdm_dept.id，翻译不到时为空）
     *
     * <p>由 iHR 数据每轮重新翻译，允许回退为空，故更新时始终写库。</p>
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long parentDeptId;

    /**
     * 部门类型：COMPANY / DIVISION / DEPARTMENT 等
     */
    private String deptType;

    /**
     * 部门状态：ENABLE / DISABLE
     */
    private String deptStatus;

    /**
     * 部门负责人ID（mdm_emp.id，翻译不到时为空）
     *
     * <p>由 iHR staffId 每轮重新翻译，允许回退为空，故更新时始终写库。</p>
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long principalEmpId;

    /**
     * 排序号
     */
    private Integer sequence;

    /**
     * 首次建档来源系统：IHR
     */
    private String srcSysCode;

    /**
     * 数据质量标识：0-正常 1-存在质量问题（停发变更事件）
     */
    private Integer dqFlag;

    /**
     * 数据质量问题原因（dqFlag=1 时有值；质量恢复为正常时需要显式置空）
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String dqReason;

    /**
     * iHR 部门 UUID（非表字段，仅质量门禁告警样例查询填充）
     */
    @TableField(exist = false)
    private String ihrDeptUuid;

    /**
     * iHR 部门 ID（非表字段，仅质量门禁告警样例查询填充）
     */
    @TableField(exist = false)
    private String ihrDeptId;
}
