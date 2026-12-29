package com.cacch.integration.integration.hongtu.client.dto;

import com.cacch.integration.common.constant.hongtu.HongtuPersonConstants;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 鸿图（旷视）通用响应基类
 *
 * <p>统一信封字段（code / msg / data）仅在此声明一次，各接口响应 DTO 继承本类并指定 data 泛型。</p>
 *
 * @param <T> data 业务数据类型
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class HongtuBaseResponse<T> {

    /**
     * 业务返回码，0 表示成功
     */
    @JsonProperty("code")
    private Integer code;

    /**
     * 提示信息，成功时为「成功」
     */
    @JsonProperty("msg")
    private String msg;

    /**
     * 业务数据
     */
    @JsonProperty("data")
    private T data;

    /**
     * 是否成功（code = 0）
     *
     * @return true 表示成功
     */
    public boolean isSuccess() {
        return code != null && code == HongtuPersonConstants.SUCCESS_CODE;
    }
}
