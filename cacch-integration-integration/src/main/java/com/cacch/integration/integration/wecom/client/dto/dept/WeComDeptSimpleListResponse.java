package com.cacch.integration.integration.wecom.client.dto.dept;

import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 企微获取子部门 ID 列表响应 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeComDeptSimpleListResponse extends WeComBaseResponse {

    /**
     * 子部门 ID 列表；部门为空时企微不返回该字段
     */
    @JsonProperty("department_id")
    private List<WeComDeptIdInfo> departmentId;
}
