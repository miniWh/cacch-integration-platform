package com.cacch.integration.integration.ihr.client.dto;

import lombok.Data;

import java.util.List;

/**
 * IHR 获取职务清单 — 职务项响应 DTO
 *
 * <p>字段与 iHR 原文字段一一对应（平铺存储）；其中 {@code positonGradeList} 原文拼写缺少字母 i，
 * 为保证反序列化正确按原文照抄，不做纠正。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class IhrJobTitle {

    /**
     * 职务ID（String UUID）
     */
    private String id;

    /**
     * 公司ID（String UUID）
     */
    private String companyId;

    /**
     * 创建时间（毫秒时间戳）
     */
    private Long createdDate;

    /**
     * 更新时间（毫秒时间戳）
     */
    private Long updateDate;

    /**
     * 职务名称（最大长度40）
     */
    private String jobTitleName;

    /**
     * 职务简称（最大长度30）
     */
    private String abbreviation;

    /**
     * 职务编码（最大长度40）
     */
    private String jobTitleCode;

    /**
     * 职务分类ID
     */
    private String jobCategoryId;

    /**
     * 职务分类名称（最大长度40）
     */
    private String jobCategoryName;

    /**
     * 职务分类编码（最大长度40，可能含空格，如 Professional class）
     */
    private String jobCategoryCode;

    /**
     * 最高职级ID（最大长度40）
     */
    private String maxPositionGradeId;

    /**
     * 最高职级名称（最大长度40）
     */
    private String maxPositionGradeName;

    /**
     * 最低职级ID（最大长度40）
     */
    private String minPositionGradeId;

    /**
     * 最低职级名称（最大长度40）
     */
    private String minPositionGradeName;

    /**
     * 生效日期（示例 2024-04-04，字符串）
     */
    private String effectiveDate;

    /**
     * 职务薪酬等级（示例 1000，字符串）
     */
    private String positionSalaryGrade;

    /**
     * 职务描述
     */
    private String description;

    /**
     * 职务关联职级清单（原文拼写为 positonGradeList，缺少字母 i，按原文照抄；
     * 不建子表，原文仅留贴源层 raw_json）
     */
    private List<IhrJobTitleGrade> positonGradeList;
}
