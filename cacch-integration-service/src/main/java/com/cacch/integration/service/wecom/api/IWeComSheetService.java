package com.cacch.integration.service.wecom.api;

import com.cacch.integration.common.constant.wecom.WeComSheetConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetCellFormat;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;

import java.util.List;

/**
 * 企业微信在线表格服务接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComSheetService {

    /**
     * 查询在线表格子表行列信息
     *
     * @param accessToken 企微 access_token
     * @param docId       在线表格 docid
     * @return 子表属性列表响应
     */
    WeComSheetPropertiesResponse getSheetProperties(String accessToken, String docId);

    /**
     * 查询在线表格区域数据
     *
     * @param accessToken 企微 access_token
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param range       查询范围，A1 表示法
     * @return 区域数据响应
     */
    WeComSheetRangeDataResponse getSheetRangeData(String accessToken, String docId, String sheetId, String range);

    /**
     * 修改在线表格内容：从指定单元格起按行写入文本，可按列附带单元格文字样式
     *
     * @param accessToken 企微 access_token
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param startRow    起始行编号，从 0 开始
     * @param startColumn 起始列编号，从 0 开始
     * @param rows        待写入文本行，外层为行、内层为列
     * @param cellFormat  写入单元格统一套用的样式，可为 null；为 null 时不传样式
     * @throws BizException 超过单次写入上限或写入失败
     */
    void updateRange(String accessToken, String docId, String sheetId, int startRow, int startColumn,
                     List<List<String>> rows, WeComSheetCellFormat cellFormat);

    /**
     * 修改在线表格内容：从指定单元格起按行写入文本，每行可单独指定单元格文字样式
     *
     * @param accessToken    企微 access_token
     * @param docId          在线表格 docid
     * @param sheetId        子表 ID
     * @param startRow       起始行编号，从 0 开始
     * @param startColumn    起始列编号，从 0 开始
     * @param rows           待写入文本行，外层为行、内层为列
     * @param rowCellFormats 与 {@code rows} 一一对应的行样式，元素为 null 时该行不传样式
     * @throws BizException 超过单次写入上限、行样式数量与行数不一致或写入失败
     */
    void updateRangeWithRowFormats(String accessToken, String docId, String sheetId, int startRow, int startColumn,
                                   List<List<String>> rows, List<WeComSheetCellFormat> rowCellFormats);

    /**
     * 删除在线表格行：每段以 {起始序号, 行数} 表示，序号原样透传给企微 delete_dimension_request，不做基底换算
     *
     * <p>单次批量更新操作数不超过 {@link WeComSheetConstants#BATCH_UPDATE_MAX_REQUESTS}，超出时自动拆分为多次请求；
     * 调用方应按自底向上顺序传入行段，避免前段删除后行号偏移。</p>
     *
     * @param accessToken 企微 access_token
     * @param docId       在线表格 docid
     * @param sheetId     子表 ID
     * @param rowRanges   待删除行段列表，每段为 {起始序号, 行数}
     * @param dimension   删除维度取值，如 ROWS / ROW，由调用方按企微实际枚举指定
     * @throws BizException 行段参数非法或删除失败
     */
    void deleteRows(String accessToken, String docId, String sheetId, List<int[]> rowRanges, String dimension);
}
