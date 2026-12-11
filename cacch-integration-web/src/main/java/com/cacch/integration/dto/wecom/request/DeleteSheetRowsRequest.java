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
 * <p>仅用于联调测试，行段语义与 {@code IWeComSheetManager.deleteRows} 保持一致：
 * 起始行为 0 基（含表头行），行数为该段待删除的物理行数。</p>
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
     * 待删除行段列表，各段不得重叠
     */
    @NotEmpty
    @Valid
    private List<RowRange> rowRanges;

    /**
     * 单个删除行段
     */
    @Data
    public static class RowRange {

        /**
         * 起始行编号，从 0 开始（含表头行）
         */
        @NotNull
        @Min(0)
        private Integer startRow;

        /**
         * 删除行数，至少 1
         */
        @NotNull
        @Min(1)
        private Integer rowCount;
    }
}
