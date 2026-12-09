package com.cacch.integration.integration.wecom.client.dto.sheet;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 企微在线表格 — 单元格样式（接口仅支持文字样式，读取与写入共用）
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WeComSheetCellFormat {

    @JsonProperty("text_format")
    private WeComSheetTextFormat textFormat;

    /**
     * 文字样式
     */
    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class WeComSheetTextFormat {

        /**
         * 字体名称
         */
        private String font;

        /**
         * 字号
         */
        @JsonProperty("font_size")
        private Integer fontSize;

        private Boolean bold;

        private Boolean italic;

        private Boolean strikethrough;

        private Boolean underline;

        private WeComSheetColor color;
    }

    /**
     * 颜色（RGBA，取值 0~255）
     */
    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class WeComSheetColor {

        private Integer red;

        private Integer green;

        private Integer blue;

        private Integer alpha;
    }
}
