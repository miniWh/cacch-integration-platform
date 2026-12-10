package com.cacch.integration.common.dto.wecom;

import java.util.List;

/**
 * 企业微信在线表格整表读取结果
 *
 * @param lastNonEmptyRow 最后非空行编号（从 0 开始，含表头行）；仅有表头时为 0
 * @param titles          首行表头列名，下标即列编号，空表头为空字符串
 * @param rows            数据行（不含表头），下标 i 对应表格第 i + 1 行；空单元格为 {@code null}
 * @author hongfu_zhou@cacch.com
 */
public record WeComSheetData(int lastNonEmptyRow, List<String> titles, List<List<String>> rows) {
}
