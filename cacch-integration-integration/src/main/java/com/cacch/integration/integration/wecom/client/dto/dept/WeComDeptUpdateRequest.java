package com.cacch.integration.integration.wecom.client.dto.dept;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 企微更新部门请求 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComDeptUpdateRequest {

    /**
     * 企微部门 id
     */
    @JsonProperty("id")
    private Long id;

    /**
     * 部门名称，长度 1~32 字符
     */
    @JsonProperty("name")
    private String name;

    /**
     * 父部门 id
     */
    @JsonProperty("parentid")
    private Long parentId;

    /**
     * 在父部门中的排序值，必须为正整数
     */
    @JsonProperty("order")
    private Long order;
}
