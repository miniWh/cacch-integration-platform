package com.cacch.integration.service.wecom.api.impl;

import com.cacch.integration.common.constant.wecom.WeComSheetConstants;
import com.cacch.integration.common.event.wecom.WeComSheetQueryFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.WeComSheetClient;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetBatchUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetCellFormat;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.cacch.integration.service.wecom.api.IWeComSheetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 企业微信在线表格服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeComSheetServiceImpl implements IWeComSheetService {

    private final WeComSheetClient weComSheetClient;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public WeComSheetPropertiesResponse getSheetProperties(String accessToken, String docId) {
        String action = "查询子表行列信息";
        WeComSheetPropertiesRequest request = WeComSheetPropertiesRequest.builder()
                .docid(docId)
                .build();
        try {
            WeComSheetPropertiesResponse response = weComSheetClient.getSheetProperties(accessToken, request);
            assertWeComSuccess(response, action);
            return response;
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    @Override
    public WeComSheetRangeDataResponse getSheetRangeData(String accessToken, String docId, String sheetId, String range) {
        String action = "查询区域数据";
        WeComSheetRangeDataRequest request = WeComSheetRangeDataRequest.builder()
                .docid(docId)
                .sheetId(sheetId)
                .range(range)
                .build();
        try {
            WeComSheetRangeDataResponse response = weComSheetClient.getSheetRangeData(accessToken, request);
            assertWeComSuccess(response, action);
            return response;
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    @Override
    public void updateRange(String accessToken, String docId, String sheetId, int startRow, int startColumn,
                            List<List<String>> rows, List<WeComSheetCellFormat> cellFormats) {
        String action = "修改表格内容";
        WeComSheetBatchUpdateRequest request = buildUpdateRequest(docId, sheetId, startRow, startColumn, rows,
                cellFormats, action);
        try {
            assertWeComSuccess(weComSheetClient.batchUpdate(accessToken, request), action);
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    /**
     * 组装修改请求并校验单次写入上限（行 <= 1000、列 <= 200、单元格 <= 10000）；
     * 按列为单元格附带文字样式，样式为 null 的列不传
     */
    private WeComSheetBatchUpdateRequest buildUpdateRequest(String docId, String sheetId, int startRow, int startColumn,
                                                            List<List<String>> rows, List<WeComSheetCellFormat> cellFormats,
                                                            String action) {
        if (CollectionUtils.isEmpty(rows)) {
            throw new BizException(ResultCode.PARAM_INVALID, "企业微信在线表格" + action + "无待写入行");
        }
        int maxColumns = 0;
        long cells = 0;
        for (List<String> row : rows) {
            if (row == null) {
                continue;
            }
            maxColumns = Math.max(maxColumns, row.size());
            cells += row.size();
        }
        if (rows.size() > WeComSheetConstants.UPDATE_MAX_ROWS || maxColumns > WeComSheetConstants.UPDATE_MAX_COLUMNS
                || cells > WeComSheetConstants.UPDATE_MAX_CELLS) {
            throw new BizException(ResultCode.PARAM_INVALID,
                    String.format("企业微信在线表格%s超过单次上限, rows=%d, columns=%d, cells=%d", action, rows.size(), maxColumns, cells));
        }
        List<WeComSheetBatchUpdateRequest.RowData> rowData = new ArrayList<>(rows.size());
        for (List<String> row : rows) {
            List<WeComSheetBatchUpdateRequest.CellData> cellList = new ArrayList<>(row == null ? 0 : row.size());
            if (row != null) {
                for (int column = 0; column < row.size(); column++) {
                    cellList.add(WeComSheetBatchUpdateRequest.CellData.builder()
                            .cellValue(WeComSheetBatchUpdateRequest.CellValue.builder().text(row.get(column)).build())
                            .cellFormat(cellFormats != null && column < cellFormats.size() ? cellFormats.get(column) : null)
                            .build());
                }
            }
            rowData.add(WeComSheetBatchUpdateRequest.RowData.builder().values(cellList).build());
        }
        WeComSheetBatchUpdateRequest.GridData gridData = WeComSheetBatchUpdateRequest.GridData.builder()
                .startRow(startRow)
                .startColumn(startColumn)
                .rows(rowData)
                .build();
        return WeComSheetBatchUpdateRequest.builder()
                .docid(docId)
                .requests(List.of(WeComSheetBatchUpdateRequest.UpdateRequest.builder()
                        .updateRangeRequest(WeComSheetBatchUpdateRequest.UpdateRangeRequest.builder()
                                .sheetId(sheetId)
                                .gridData(gridData)
                                .build())
                        .build()))
                .build();
    }

    /**
     * 记录 ERROR 日志、发布告警事件后原样返回异常供上层重抛
     */
    private BizException handleFailure(String docId, String action, BizException e) {
        log.error("【WeComSheet】{}失败, docId={}, errCode={}, reason={}", action, docId, e.getCode(), e.getMessage(), e);
        applicationEventPublisher.publishEvent(new WeComSheetQueryFailedEvent(docId, action, e.getMessage()));
        return e;
    }

    private void assertWeComSuccess(WeComBaseResponse response, String action) {
        if (!response.isSuccess()) {
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    String.format("企业微信在线表格%s失败, errcode=%d, errmsg=%s", action, response.getErrCode(), response.getErrMsg()));
        }
    }
}
