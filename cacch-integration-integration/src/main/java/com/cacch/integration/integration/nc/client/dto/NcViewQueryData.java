package com.cacch.integration.integration.nc.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 用友 NC 视图数据查询结果
 *
 * <p>records 为视图动态字段，统一以 Map 承载，不做字段强绑定。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class NcViewQueryData {

    /**
     * 当前页数据列表
     */
    @JsonProperty("records")
    private List<Map<String, Object>> records;

    /**
     * 当前页码
     */
    @JsonProperty("pageNum")
    private Integer pageNum;

    /**
     * 每页数量
     */
    @JsonProperty("pageSize")
    private Integer pageSize;

    /**
     * 总记录数
     */
    @JsonProperty("total")
    private Long total;

    /**
     * 总页数
     */
    @JsonProperty("pages")
    private Integer pages;
}
