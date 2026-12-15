package com.cacch.integration.integration.ihr.client.dto;

import lombok.Data;

/**
 * IHR 获取职级清单 — 职级项响应 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class IhrPositionGrade {

    /**
     * 职级ID（String UUID）
     */
    private String id;

    /**
     * 创建日期（文档类型 Date，实测返回毫秒时间戳）
     */
    private Long createdDate;

    /**
     * 公司ID（String UUID）
     */
    private String companyId;

    /**
     * 职级级别
     */
    private Integer positionGradeNum;

    /**
     * 职级名称（最大长度40）
     */
    private String positionGradeName;

    /**
     * 职务分类id（职级体系已废弃该字段，改用 gradeGroupId）
     */
    private String jobCategoryId;

    /**
     * 职务分类名称（职级体系已废弃该字段，改用 gradeGroupName；最大长度40）
     */
    private String jobCategoryName;

    /**
     * 职级分组id（最大长度40）
     */
    private String gradeGroupId;

    /**
     * 职级分组名称
     */
    private String gradeGroupName;
}
