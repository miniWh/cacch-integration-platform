package com.cacch.integration.integration.ihr.client.dto;

import lombok.Data;

/**
 * IHR 获取职务清单 — 职务关联职级子项 DTO
 *
 * <p>对应职务响应中的 {@code positonGradeList} 子项；仅用于反序列化留底，
 * 不单独建表存储（原文保留在贴源层 raw_json）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class IhrJobTitleGrade {

    /**
     * 职级ID
     */
    private String id;

    /**
     * 公司ID
     */
    private String companyId;

    /**
     * 职级级别
     */
    private Integer positionGradeNum;

    /**
     * 职级名称
     */
    private String positionGradeName;

    /**
     * 职务分类ID
     */
    private String jobCategoryId;

    /**
     * 职务分类名称
     */
    private String jobCategoryName;
}
