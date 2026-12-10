package com.cacch.integration.common.dto.heart;

import java.util.Map;

/**
 * Heart 在线表格行快照
 *
 * <p>保存单行的行号与按表头名索引的单元格文本，供订单提交接口按列名取值，不依赖列顺序。</p>
 *
 * @param rowIndex 行编号，从 0 开始（含表头行）
 * @param cells    表头名到单元格文本的映射
 * @author hongfu_zhou@cacch.com
 */
public record HeartSheetOrderRow(int rowIndex, Map<String, String> cells) {

    /**
     * 按表头名读取单元格文本
     *
     * @param title 表头名，不可为空
     * @return 去除首尾空白后的文本；列不存在或单元格为空时返回 null
     */
    public String cell(String title) {
        String value = cells.get(title);
        return value == null || value.isBlank() ? null : value.trim();
    }
}
