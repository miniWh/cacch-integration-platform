package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 企微在线表格 — 获取区域数据响应
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WeComSheetRangeDataResponse extends WeComBaseResponse {

    /**
     * 表格网格数据（接口实际返回在顶层 grid_data 字段）
     */
    @JsonProperty("grid_data")
    private WeComGridData gridData;

    /**
     * 表格网格数据
     */
    @Data
    public static class WeComGridData {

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

        private List<WeComRowData> rows;
    }

    /**
     * 行数据
     */
    @Data
    public static class WeComRowData {

        private List<WeComCellData> values;
    }

    /**
     * 单元格数据（取值与文字样式）
     */
    @Data
    public static class WeComCellData {

        @JsonProperty("cell_value")
        private WeComCellValue cellValue;

        @JsonProperty("cell_format")
        private WeComSheetCellFormat cellFormat;
    }

    /**
     * 单元格取值，文本与超链接二选一
     */
    @Data
    public static class WeComCellValue {

        private String text;

        private WeComCellLink link;
    }

    /**
     * 超链接内容
     */
    @Data
    public static class WeComCellLink {

        private String text;

        private String url;
    }
}
