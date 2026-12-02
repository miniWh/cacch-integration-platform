package com.cacch.integration.integration.nc.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用友 NC 获取 Token 响应
 *
 * <p>信封字段继承自 {@link NcBaseResponse}，data 为 Token 数据。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class NcGetTokenResponse extends NcBaseResponse<NcTokenInfo> {
}
