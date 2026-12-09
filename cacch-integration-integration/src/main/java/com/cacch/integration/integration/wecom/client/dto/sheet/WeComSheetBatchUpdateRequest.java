package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 企微在线表格 — 修改表格内容请求
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComSheetBatchUpdateRequest {

    private String docid;

    private List<UpdateRequest> requests;

    /**
     * 单个更新请求
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UpdateRequest {

        @JsonProperty("update_range_request")
        private UpdateRangeRequest updateRangeRequest;
    }

    /**
     * 更新区域请求
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UpdateRangeRequest {

        @JsonProperty("sheet_id")
        private String sheetId;

        @JsonProperty("grid_data")
        private GridData gridData;
    }

    /**
     * 表格网格数据
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GridData {

        /**
         * 起始行编号，从 0 开始
         */
        @JsonProperty("start_row")
        private Integer startRow;

        /**
         * 起始列编号，从 0 开始
         */
        @JsonProperty("start_column")
        private Integer startColumn;

        private List<RowData> rows;
    }

    /**
     * 行数据
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RowData {

        private List<CellData> values;
    }

    /**
     * 单元格数据（取值与可选的文字样式）
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CellData {

        @JsonProperty("cell_value")
        private CellValue cellValue;

        @JsonProperty("cell_format")
        private WeComSheetCellFormat cellFormat;
    }

    /**
     * 单元格取值（仅文本）
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CellValue {

        private String text;
    }
}
