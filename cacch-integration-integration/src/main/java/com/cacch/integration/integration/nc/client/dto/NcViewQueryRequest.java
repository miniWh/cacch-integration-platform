package com.cacch.integration.integration.nc.client.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 用友 NC 视图数据查询请求
 *
 * <p>NC 视图查询为统一接口，通过 viewname 指定查询视图。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class NcViewQueryRequest {

    /**
     * 用户编码
     */
    @JsonProperty("usercode")
    private String usercode;

    /**
     * 访问令牌
     */
    @JsonProperty("token")
    private String token;

    /**
     * 视图名称
     */
    @JsonProperty("viewname")
    private String viewname;

    /**
     * 客户编码
     */
    @JsonProperty("code")
    private String code;

    /**
     * 页码
     */
    @JsonProperty("pageNum")
    private Integer pageNum;

    /**
     * 每页数量
     */
    @JsonProperty("pageSize")
    private Integer pageSize;
}
