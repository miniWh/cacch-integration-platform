package com.cacch.integration.service.wecom.api;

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
     * @param cellFormats 按列的单元格样式（下标为列在 rows 内的偏移），可为 null；元素为 null 时该列不传样式
     * @throws BizException 超过单次写入上限或写入失败
     */
    void updateRange(String accessToken, String docId, String sheetId, int startRow, int startColumn,
                     List<List<String>> rows, List<WeComSheetCellFormat> cellFormats);
}
