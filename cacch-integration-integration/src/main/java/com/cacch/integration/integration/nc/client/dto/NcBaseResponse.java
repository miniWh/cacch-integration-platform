package com.cacch.integration.integration.nc.client.dto;

import com.cacch.integration.common.constant.nc.NcConstants;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 用友 NC 通用响应基类
 *
 * <p>统一信封字段（message / errMsg / data / code / success）仅在此声明一次，
 * 各接口响应 DTO 继承本类并指定 data 泛型。</p>
 *
 * @param <T> data 业务数据类型
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class NcBaseResponse<T> {

    /**
     * 提示信息，成功时通常为「成功」
     */
    @JsonProperty("message")
    private String message;

    /**
     * 错误信息
     */
    @JsonProperty("errMsg")
    private String errMsg;

    /**
     * 业务数据
     */
    @JsonProperty("data")
    private T data;

    /**
     * 返回编码，成功为 200
     */
    @JsonProperty("code")
    private String code;

    /**
     * 状态标识，成功为 true
     */
    @JsonProperty("success")
    private String success;

    /**
     * 是否成功（code=200 且 success=true）
     *
     * @return true 表示成功
     */
    public boolean isSuccess() {
        return NcConstants.SUCCESS_CODE.equals(code)
                && NcConstants.SUCCESS_FLAG_TRUE.equalsIgnoreCase(success);
    }
}
