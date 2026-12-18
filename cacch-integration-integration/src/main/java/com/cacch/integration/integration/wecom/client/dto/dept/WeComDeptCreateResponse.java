package com.cacch.integration.integration.wecom.client.dto.dept;

import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 企微创建部门响应 DTO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WeComDeptCreateResponse extends WeComBaseResponse {

    /**
     * 企微自动分配的部门 id
     */
    @JsonProperty("id")
    private Long id;
}
