package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.TableName;
import com.cacch.integration.entity.base.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 职务主数据主档 DO —— 映射 PG 表 {@code mdm_job_title}
 *
 * <p>主档本体不存来源标识（iHR 职务 uuid 经 {@code mdm_job_title_src_ref} 映射），
 * 职务定位与多源追溯经 src_ref 进行；标准公共字段继承自 {@link BaseDO}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mdm_job_title")
public class MdmJobTitleDO extends BaseDO {

    /**
     * 职务名称
     */
    private String jobTitleName;

    /**
     * 职务简称
     */
    private String abbreviation;

    /**
     * 职务编码
     */
    private String jobTitleCode;

    /**
     * 职务分类 ID
     */
    private String jobCategoryId;

    /**
     * 职务分类名称
     */
    private String jobCategoryName;

    /**
     * 职务分类编码
     */
    private String jobCategoryCode;

    /**
     * 最高职级 ID
     */
    private String maxPositionGradeId;

    /**
     * 最高职级名称
     */
    private String maxPositionGradeName;

    /**
     * 最低职级 ID
     */
    private String minPositionGradeId;

    /**
     * 最低职级名称
     */
    private String minPositionGradeName;

    /**
     * 生效日期
     */
    private String effectiveDate;

    /**
     * 职务薪酬等级
     */
    private String positionSalaryGrade;

    /**
     * 职务描述
     */
    private String description;

    /**
     * 职务状态：ENABLE-启用 / DISABLE-停用
     */
    private String jobTitleState;

    /**
     * 首次建档来源系统：IHR
     */
    private String srcSysCode;
}
