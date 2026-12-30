package com.cacch.integration.integration.wecom.client.dto.dept;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 企微子部门 ID 列表元素 DTO — 仅含 id / parentid / order
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeComDeptIdInfo {

    /**
     * 部门 id
     */
    @JsonProperty("id")
    private Long id;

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
