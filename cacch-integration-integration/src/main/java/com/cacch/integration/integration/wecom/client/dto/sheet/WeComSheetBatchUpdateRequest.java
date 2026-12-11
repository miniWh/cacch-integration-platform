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

        /**
         * 删除行列请求（与 update_range_request 同级，二选一）
         */
        @JsonProperty("delete_dimension_request")
        private DeleteDimensionRequest deleteDimensionRequest;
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

    /**
     * 删除行列请求：按行/列下标区间物理删除，区间左闭右开、下标从 0 开始（与 grid_data.start_row 一致）
     */
    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DeleteDimensionRequest {

        @JsonProperty("sheet_id")
        private String sheetId;

        /**
         * 维度：ROWS 删除行，COLUMNS 删除列
         */
        @JsonProperty("dimension")
        private String dimension;

        /**
         * 起始序号，从 0 开始
         */
        @JsonProperty("start_index")
        private Integer startIndex;

        /**
         * 结束序号（不含），从 0 开始
         */
        @JsonProperty("end_index")
        private Integer endIndex;
    }
}
