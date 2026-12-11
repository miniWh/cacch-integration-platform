package com.cacch.integration.dto.wecom.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 删除企微在线表格行请求
 *
 * <p>仅用于联调测试：行段序号原样透传给企微
 * {@code delete_dimension_request} 的 {@code start_index} / {@code end_index}，
 * 由调用方自行组合取值以确认企微对下标基底与开闭区间的真实语义。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class DeleteSheetRowsRequest {

    /**
     * 在线表格 docid
     */
    @NotBlank
    private String docId;

    /**
     * 子表 ID
     */
    @NotBlank
    private String sheetId;

    /**
     * 删除维度取值（如 ROWS / ROW），为空时默认 ROWS，用于验证企微实际接受的枚举值
     */
    private String dimension;

    /**
     * 待删除行段列表，各段不得重叠
     */
    @NotEmpty
    @Valid
    private List<RowRange> rowRanges;

    /**
     * 单个删除行段，序号原样透传，不做基底换算
     */
    @Data
    public static class RowRange {

        /**
         * 起始行序号，原样透传为 start_index
         */
        @NotNull
        @Min(0)
        private Integer startIndex;

        /**
         * 终止行序号，原样透传为 end_index
         */
        @NotNull
        @Min(1)
        private Integer endIndex;
    }
}
