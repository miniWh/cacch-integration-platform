package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * 企微在线表格 — 获取子表行列信息请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComSheetPropertiesRequest {

    private String docid;
}
