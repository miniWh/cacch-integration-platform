package com.cacch.integration.entity.mdm;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * iHR 职务信息规范化 DO —— 映射 PG 表 {@code ods_ihr_job_title}
 *
 * <p>规范化层：字段清洗后的 iHR 职务单条最新快照，
 * 业务主键为 {@code ihr_job_title_uuid}（UNIQUE 约束），
 * {@code rowHash} 用于行级幂等短路，{@code verNo} 每次内容变更递增。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@TableName("ods_ihr_job_title")
public class OdsIhrJobTitleDO {

    /**
     * 内部主键
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * iHR 职务 UUID（业务主键）
     */
    private String ihrJobTitleUuid;

    /**
     * 公司 ID（String UUID）
     */
    private String companyId;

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
     * iHR 创建时间（原始毫秒时间戳字符串）
     */
    private String createdDate;

    /**
     * iHR 更新时间（原始毫秒时间戳字符串）
     */
    private String updateDate;

    /**
     * 变更检测哈希（SHA-256，未变则幂等短路）
     */
    private String rowHash;

    /**
     * 数据版本号（首次 1，每次内容变更 +1）
     */
    private Integer verNo;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer isDeleted;
}
