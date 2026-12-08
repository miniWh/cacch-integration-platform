package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 企微在线表格子表属性
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class WeComSheetProperty {

    @JsonProperty("sheet_id")
    private String sheetId;

    private String title;

    @JsonProperty("row_count")
    private Integer rowCount;

    @JsonProperty("column_count")
    private Integer columnCount;
}
