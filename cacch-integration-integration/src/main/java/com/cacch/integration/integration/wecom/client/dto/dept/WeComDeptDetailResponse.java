package com.cacch.integration.integration.wecom.client.dto.dept;

import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 企微获取单个部门详情响应 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeComDeptDetailResponse extends WeComBaseResponse {

    /**
     * 部门详情
     */
    @JsonProperty("department")
    private WeComDeptDetailInfo department;
}
