package com.cacch.integration.integration.nc.client.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 用友 NC 获取 Token 请求数据体
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class NcGetTokenReqData {

    /**
     * 用户编码，出站字段名为 usercode
     */
    @JsonProperty("usercode")
    @JsonAlias("userCode")
    private String usercode;
}
