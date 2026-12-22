package com.cacch.integration.manager.wecom.api;

import com.cacch.integration.common.dto.wecom.WeComSheetData;
import com.cacch.integration.common.exception.BizException;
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
     * @param cellFormat  写入单元格统一套用的样式，可为 null；为 null 时套用默认文字样式（宋体、10 号字）
     */
    void updateRange(String docId, String sheetId, int startRow, int startColumn, List<List<String>> rows,
                     WeComSheetCellFormat cellFormat);

    /**
     * 修改在线表格内容：从指定单元格起按行写入文本，每行可单独指定单元格文字样式
     *
     * <p>明细行与汇总行需样式不同时使用本方法，使两类行在同一次请求内写入，避免同一文档短间隔连续写。
     * 元素为 null 的行套用默认文字样式（宋体、10 号字）。</p>
     *
     * @param docId          在线表格 docid
     * @param sheetId        子表 ID
     * @param startRow       起始行编号，从 0 开始
     * @param startColumn    起始列编号，从 0 开始
     * @param rows           待写入文本行，外层为行、内层为列
     * @param rowCellFormats 与 {@code rows} 一一对应的行样式，元素可为 null
     */
    void updateRangeWithRowFormats(String docId, String sheetId, int startRow, int startColumn,
                                   List<List<String>> rows, List<WeComSheetCellFormat> rowCellFormats);

    /**
     * 删除在线表格行（物理删除）：每段以 {起始序号, 行数} 表示，序号原样透传，不做基底换算，各段不得重叠
     *
     * <p>行段按起始序号自底向上排序后删除，避免前段删除后行号偏移；单次批量更新操作数上限 5，超出时自动分批。</p>
     *
     * @param docId     在线表格 docid
     * @param sheetId   子表 ID
     * @param rowRanges 待删除行段列表，每段为 {起始序号, 行数}
     * @param dimension 删除维度取值，如 ROWS / ROW，由调用方按企微实际枚举指定
     * @throws BizException 行段参数非法或删除失败
     */
    void deleteRows(String docId, String sheetId, List<int[]> rowRanges, String dimension);

    /**
     * 一次性读取子表整表数据，并在本地解析表头列名与最后非空行
     *
     * <p>按企微单次读取上限（行数、列数、单元格数）自上而下分块读取，避免表头、非空行定位、
     * 数据行分别发起多次请求；单元格文本优先取值，其次取链接文本。</p>
     *
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param rowCount    接口返回的子表行数
     * @param columnCount 子表总列数
     * @return 整表读取结果（表头列名、数据行、最后非空行）
     * @throws BizException 读取失败
     */
    WeComSheetData readWholeSheet(String docId, String sheetId, int rowCount, int columnCount);
}
