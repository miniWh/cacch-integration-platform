package com.cacch.integration.integration.wecom.client.dto.user;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 企微创建成员请求 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComUserCreateRequest {

    /**
     * 成员 userid，本项目取员工工号
     */
    @JsonProperty("userid")
    private String userId;

    /**
     * 成员姓名
     */
    @JsonProperty("name")
    private String name;

    /**
     * 手机号
     */
    @JsonProperty("mobile")
    private String mobile;

    /**
     * 所属企微部门 ID 列表
     */
    @JsonProperty("department")
    private List<Long> department;

    /**
     * 职务
     */
    @JsonProperty("position")
    private String position;

    /**
     * 性别，1-男 2-女
     */
    @JsonProperty("gender")
    private String gender;

    /**
     * 别名（英文名）
     */
    @JsonProperty("alias")
    private String alias;

    /**
     * 是否启用，1-启用 0-禁用
     */
    @JsonProperty("enable")
    private Integer enable;

    /**
     * 直属领导 userid 列表
     */
    @JsonProperty("direct_leader")
    private List<String> directLeader;
}
