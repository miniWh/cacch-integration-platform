package com.cacch.integration.integration.hongtu.client.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 鸿图（旷视）根据 uuid 返回人员信息请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HongtuPersonQueryRequest {

    /**
     * 员工、访客 uuid，必填
     */
    @JsonProperty("uuid")
    private String uuid;
}
