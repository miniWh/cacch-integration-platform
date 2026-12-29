package com.cacch.integration.integration.wecom.client.dto.user;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 企微通讯录成员创建 / 更新 / 删除响应
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class WeComUserOperateResponse {

    /**
     * 错误码，0 表示成功
     */
    @JsonProperty("errcode")
    private Integer errCode;

    /**
     * 错误描述
     */
    @JsonProperty("errmsg")
    private String errMsg;
}
