package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

/**
 * 企微在线表格 — 获取区域数据请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComSheetRangeDataRequest {

    private String docid;

    @JsonProperty("sheet_id")
    private String sheetId;

    /**
     * 查询范围，A1 表示法，如 A1:B2；单次限制：行数 <= 1000、列数 <= 200、单元格总数 <= 10000
     */
    private String range;
}
