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
import java.util.Collections;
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
                            List<List<String>> rows, WeComSheetCellFormat cellFormat) {
        String action = "修改表格内容";
        WeComSheetBatchUpdateRequest request = buildUpdateRequest(docId, sheetId, startRow, startColumn, rows,
                Collections.nCopies(rows == null ? 0 : rows.size(), cellFormat), action);
        try {
            assertWeComSuccess(weComSheetClient.batchUpdate(accessToken, request), action);
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    @Override
    public void updateRangeWithRowFormats(String accessToken, String docId, String sheetId, int startRow,
                                          int startColumn, List<List<String>> rows,
                                          List<WeComSheetCellFormat> rowCellFormats) {
        String action = "修改表格内容";
        WeComSheetBatchUpdateRequest request = buildUpdateRequest(docId, sheetId, startRow, startColumn, rows, rowCellFormats, action);
        try {
            assertWeComSuccess(weComSheetClient.batchUpdate(accessToken, request), action);
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    @Override
    public void deleteRows(String accessToken, String docId, String sheetId, List<int[]> rowRanges, String dimension) {
        String action = "删除表格行";
        if (CollectionUtils.isEmpty(rowRanges)) {
            throw new BizException(ResultCode.PARAM_INVALID, "企业微信在线表格" + action + "无待删除行");
        }
        List<WeComSheetBatchUpdateRequest.UpdateRequest> requests = new ArrayList<>(rowRanges.size());
        for (int[] range : rowRanges) {
            if (range == null || range.length < 2 || range[0] < 0 || range[1] < 1) {
                throw new BizException(ResultCode.PARAM_INVALID, "企业微信在线表格" + action + "行段参数非法");
            }
            // 行段序号由调用方给定，原样透传 start_index / end_index，不做基底换算
            requests.add(WeComSheetBatchUpdateRequest.UpdateRequest.builder()
                    .deleteDimensionRequest(WeComSheetBatchUpdateRequest.DeleteDimensionRequest.builder()
                            .sheetId(sheetId)
                            .dimension(dimension)
                            .startIndex(range[0])
                            .endIndex(range[0] + range[1])
                            .build())
                    .build());
        }
        for (int start = 0; start < requests.size(); start += WeComSheetConstants.BATCH_UPDATE_MAX_REQUESTS) {
            int end = Math.min(requests.size(), start + WeComSheetConstants.BATCH_UPDATE_MAX_REQUESTS);
            WeComSheetBatchUpdateRequest request = WeComSheetBatchUpdateRequest.builder()
                    .docid(docId)
                    .requests(new ArrayList<>(requests.subList(start, end)))
                    .build();
            try {
                assertWeComSuccess(weComSheetClient.batchUpdate(accessToken, request), action);
            } catch (BizException e) {
                throw handleFailure(docId, action, e);
            }
        }
    }

    /**
     * 组装修改请求并校验单次写入上限（行 <= 1000、列 <= 200、单元格 <= 10000）；
     * 单元格按行附带文字样式，某行样式为 null 时该行不传
     */
    private WeComSheetBatchUpdateRequest buildUpdateRequest(String docId, String sheetId, int startRow, int startColumn,
                                                            List<List<String>> rows,
                                                            List<WeComSheetCellFormat> rowCellFormats,
                                                            String action) {
        if (CollectionUtils.isEmpty(rows)) {
            throw new BizException(ResultCode.PARAM_INVALID, "企业微信在线表格" + action + "无待写入行");
        }
        if (rowCellFormats != null && rowCellFormats.size() != rows.size()) {
            throw new BizException(ResultCode.PARAM_INVALID,
                    String.format("企业微信在线表格%s行样式数量与行数不一致, rows=%d, formats=%d", action, rows.size(), rowCellFormats.size()));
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
        for (int i = 0; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            WeComSheetCellFormat cellFormat = rowCellFormats == null ? null : rowCellFormats.get(i);
            List<WeComSheetBatchUpdateRequest.CellData> cellList = new ArrayList<>(row == null ? 0 : row.size());
            if (row != null) {
                for (String s : row) {
                    cellList.add(WeComSheetBatchUpdateRequest.CellData.builder()
                            .cellValue(WeComSheetBatchUpdateRequest.CellValue.builder().text(s).build())
                            .cellFormat(cellFormat)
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
