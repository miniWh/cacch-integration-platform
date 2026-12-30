package com.cacch.integration.integration.wecom.client.dto.dept;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 企微单个部门详情 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeComDeptDetailInfo {

    /**
     * 部门 id
     */
    @JsonProperty("id")
    private Long id;

    /**
     * 部门名称
     */
    @JsonProperty("name")
    private String name;

    /**
     * 部门英文名称
     */
    @JsonProperty("name_en")
    private String nameEn;

    /**
     * 部门负责人的 UserID 列表
     */
    @JsonProperty("department_leader")
    private List<String> departmentLeader;

    /**
     * 父部门 id，根部门为 1
     */
    @JsonProperty("parentid")
    private Long parentId;

    /**
     * 在父部门中的排序值
     */
    @JsonProperty("order")
    private Long order;
}
