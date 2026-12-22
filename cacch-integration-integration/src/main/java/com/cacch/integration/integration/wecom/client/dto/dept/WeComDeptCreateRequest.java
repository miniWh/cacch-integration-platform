package com.cacch.integration.integration.wecom.client.dto.dept;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 企微创建部门请求 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComDeptCreateRequest {

    /**
     * 部门名称，长度 1~32 字符
     */
    @JsonProperty("name")
    private String name;

    /**
     * 父部门 id，根部门为 1
     */
    @JsonProperty("parentid")
    private Long parentId;

    /**
     * 在父部门中的排序值，必须为正整数
     */
    @JsonProperty("order")
    private Long order;

    /**
     * 指定部门 ID（可选），1~32 位正整数；
     * 与 iHR 部门数字 ID 对齐，便于后续 UPDATE/DELETE 按同一 ID 操作。
     */
    @JsonProperty("id")
    private Long id;
}
