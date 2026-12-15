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
 * iHR 职级信息规范化 DO —— 映射 PG 表 {@code ods_ihr_position_grade}
 *
 * <p>规范化层：字段清洗后的 iHR 职级单条最新快照，
 * 业务主键为 {@code ihr_position_grade_uuid}（UNIQUE 约束），
 * {@code rowHash} 用于行级幂等短路，{@code verNo} 每次内容变更递增。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@TableName("ods_ihr_position_grade")
public class OdsIhrPositionGradeDO {

    /**
     * 内部主键
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * iHR 职级 UUID（业务主键）
     */
    private String ihrPositionGradeUuid;

    /**
     * 公司 ID（String UUID）
     */
    private String companyId;

    /**
     * 职级级别（排序依据）
     */
    private Integer positionGradeNum;

    /**
     * 职级名称（iHR 最大长度40）
     */
    private String positionGradeName;

    /**
     * 职级分组 ID（iHR 最大长度40）
     */
    private String gradeGroupId;

    /**
     * 职级分组名称
     */
    private String gradeGroupName;

    /**
     * 职务分类 ID（iHR 已废弃字段，仅贴源留底）
     */
    private String jobCategoryId;

    /**
     * 职务分类名称（iHR 已废弃字段，仅贴源留底）
     */
    private String jobCategoryName;

    /**
     * iHR 创建时间（原始毫秒时间戳字符串）
     */
    private String createdDate;

    /**
     * 变更检测哈希（SHA-256，未变则幂等短路）
     */
    private String rowHash;

    /**
     * 数据版本号（首次 1，每次内容变更 +1）
     */
    private Integer verNo;

    /**
     * 数据质量标记：0-正常 1-存在质量问题
     */
    private Integer dqFlag;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer isDeleted;
}
