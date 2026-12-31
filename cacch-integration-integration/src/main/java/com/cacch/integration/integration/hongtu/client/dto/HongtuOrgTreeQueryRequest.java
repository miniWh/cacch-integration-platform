package com.cacch.integration.integration.hongtu.client.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 鸿图（旷视）查询组织树请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HongtuOrgTreeQueryRequest {

    /**
     * 机构名，非必填；为空查询全量组织树
     */
    @JsonProperty("orgName")
    private String orgName;
}
