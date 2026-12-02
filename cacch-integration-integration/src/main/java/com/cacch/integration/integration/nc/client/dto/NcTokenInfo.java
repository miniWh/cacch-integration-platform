package com.cacch.integration.integration.nc.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 用友 NC Token 数据
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class NcTokenInfo {

    /**
     * 访问令牌
     */
    @JsonProperty("token")
    private String token;
}
