package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 职级主数据主档 DO —— 映射 PG 表 {@code mdm_position_grade}
 *
 * <p>主档本体不存来源标识（iHR 职级 uuid 经 {@code mdm_position_grade_src_ref} 映射），
 * 职级定位与多源追溯经 src_ref 进行；标准公共字段继承自 {@link BaseDO}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_position_grade")
public class MdmPositionGradeDO extends BaseDO {

    /**
     * 职级级别（iHR positionGradeNum，排序依据）
     */
    private Integer gradeNum;

    /**
     * 职级名称（iHR positionGradeName）
     */
    private String gradeName;

    /**
     * 职级分组 ID
     */
    private String gradeGroupId;

    /**
     * 职级分组名称
     */
    private String gradeGroupName;

    /**
     * 职级状态：ENABLE-启用 / DISABLE-停用
     */
    private String gradeState;

    /**
     * 首次建档来源系统：IHR
     */
    private String srcSysCode;
}
