package com.cacch.integration.manager.wecom.api;

import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetCellFormat;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;

import java.util.List;

/**
 * 企业微信在线表格编排接口（对外唯一入口）
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComSheetManager {

    /**
     * 查询在线表格子表行列信息（使用配置中的自建应用 corpid + secret 鉴权）
     *
     * @param docId 在线表格 docid
     * @return 子表属性列表响应
     */
    WeComSheetPropertiesResponse getSheetProperties(String docId);

    /**
     * 查询在线表格区域数据（使用配置中的自建应用 corpid + secret 鉴权）
     *
     * @param docId   在线表格 docid
     * @param sheetId 子表 ID
     * @param range   查询范围，A1 表示法
     * @return 区域数据响应
     */
    WeComSheetRangeDataResponse getSheetRangeData(String docId, String sheetId, String range);

    /**
     * 修改在线表格内容：从指定单元格起按行写入文本，可统一附带单元格文字样式（使用配置中的自建应用 corpid + secret 鉴权）
     *
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param startRow    起始行编号，从 0 开始
     * @param startColumn 起始列编号，从 0 开始
     * @param rows        待写入文本行，外层为行、内层为列
     * @param cellFormat  写入单元格统一套用的样式，可为 null；为 null 时不传样式
     */
    void updateRange(String docId, String sheetId, int startRow, int startColumn, List<List<String>> rows,
                     WeComSheetCellFormat cellFormat);

    /**
     * 读取子表首行表头列名（下标即列编号，空表头为空字符串）
     *
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param columnCount 子表总列数
     * @return 表头列名列表
     */
    List<String> getHeaderTitles(String docId, String sheetId, int columnCount);

    /**
     * 定位子表最后一个非空行：自底部向上分块读取，跳过表头行（第 0 行）
     *
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param rowCount    接口返回的子表行数（仅在该范围内扫描）
     * @param columnCount 子表总列数
     * @return 最后非空行编号（从 0 开始）；仅有表头时返回 0
     */
    int resolveLastNonEmptyRow(String docId, String sheetId, int rowCount, int columnCount);
}
