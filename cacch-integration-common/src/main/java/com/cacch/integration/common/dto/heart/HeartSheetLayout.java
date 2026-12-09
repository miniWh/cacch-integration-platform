package com.cacch.integration.common.dto.heart;

import java.util.List;

/**
 * Heart「待建订单」在线表格布局信息
 *
 * @param docId           文档 docId
 * @param sheetId         子表 ID
 * @param rowCount        接口返回的子表行数（仅表示已存在的行，在线表格行按需扩展，不作为可写入上限）
 * @param columnCount     子表总列数
 * @param titles          表头列名，下标即列编号（从 0 开始），空表头为空字符串
 * @param lastNonEmptyRow 最后非空行编号（从 0 开始），仅有表头时为 0
 * @author hongfu_zhou@cacch.com
 */
public record HeartSheetLayout(String docId, String sheetId, int rowCount, int columnCount, List<String> titles,
                               int lastNonEmptyRow) {

    /**
     * 按列名查列编号
     *
     * @param title 表头列名
     * @return 列编号（从 0 开始），未找到时返回 -1
     */
    public int columnIndex(String title) {
        return title == null ? -1 : titles.indexOf(title);
    }
}
