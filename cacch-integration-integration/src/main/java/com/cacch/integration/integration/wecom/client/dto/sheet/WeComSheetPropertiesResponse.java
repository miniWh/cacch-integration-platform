package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 企微在线表格 — 获取子表行列信息响应
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WeComSheetPropertiesResponse extends WeComBaseResponse {

    private List<WeComSheetProperty> properties;
}
