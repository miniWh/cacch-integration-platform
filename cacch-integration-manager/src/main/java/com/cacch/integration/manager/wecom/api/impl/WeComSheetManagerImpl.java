package com.cacch.integration.manager.wecom.api.impl;

import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.constant.wecom.WeComSheetConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetCellFormat;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import com.cacch.integration.manager.wecom.api.IWeComSheetManager;
import com.cacch.integration.manager.wecom.api.IWeComTokenManager;
import com.cacch.integration.service.wecom.api.IWeComSheetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 企业微信在线表格编排实现 — 使用自建应用配置获取 access_token 后调用 Service
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComSheetManagerImpl implements IWeComSheetManager {

    private final IWeComSheetService weComSheetService;
    private final IWeComTokenManager weComTokenManager;
    private final WeComProperties weComProperties;

    @Override
    public WeComSheetPropertiesResponse getSheetProperties(String docId) {
        return execute("查询子表行列信息", () -> weComSheetService.getSheetProperties(resolveAccessToken(), docId));
    }

    @Override
    public WeComSheetRangeDataResponse getSheetRangeData(String docId, String sheetId, String range) {
        return execute("查询区域数据", () -> weComSheetService.getSheetRangeData(resolveAccessToken(), docId, sheetId, range));
    }

    @Override
    public void updateRange(String docId, String sheetId, int startRow, int startColumn, List<List<String>> rows,
                            List<WeComSheetCellFormat> cellFormats) {
        execute("修改表格内容", () -> {
            weComSheetService.updateRange(resolveAccessToken(), docId, sheetId, startRow, startColumn, rows, cellFormats);
            return null;
        });
    }

    @Override
    public int resolveLastNonEmptyRow(String docId, String sheetId, int rowCount, int columnCount) {
        int columns = Math.max(1, columnCount);
        int chunkRows = Math.max(1, Math.min(WeComSheetConstants.UPDATE_MAX_ROWS, WeComSheetConstants.UPDATE_MAX_CELLS / columns));
        int end = Math.max(1, rowCount);
        while (end > 1) {
            int start = Math.max(1, end - chunkRows);
            String range = toColumnName(0) + (start + 1) + ":" + toColumnName(columns - 1) + end;
            WeComSheetRangeDataResponse response = getSheetRangeData(docId, sheetId, range);
            List<WeComSheetRangeDataResponse.WeComRowData> rows = extractRows(response);
            for (int i = rows.size() - 1; i >= 0; i--) {
                if (isNonEmptyRow(rows.get(i))) {
                    log.info("【WeComSheet】定位最后非空行, sheetId={}, row={}", sheetId, start + i);
                    return start + i;
                }
            }
            end = start;
        }
        log.info("【WeComSheet】子表无数据行, sheetId={}", sheetId);
        return 0;
    }

    @Override
    public List<String> getHeaderTitles(String docId, String sheetId, int columnCount) {
        int columns = Math.max(1, columnCount);
        String range = toColumnName(0) + "1:" + toColumnName(columns - 1) + "1";
        List<WeComSheetRangeDataResponse.WeComRowData> rows = extractRows(getSheetRangeData(docId, sheetId, range));
        List<WeComSheetRangeDataResponse.WeComCellData> cells =
                rows.isEmpty() || rows.getFirst().getValues() == null ? List.of() : rows.getFirst().getValues();
        List<String> titles = new ArrayList<>(columns);
        for (int i = 0; i < columns; i++) {
            String text = i < cells.size() && cells.get(i) != null && cells.get(i).getCellValue() != null
                    ? cells.get(i).getCellValue().getText() : null;
            titles.add(StringUtils.hasText(text) ? text.trim() : "");
        }
        log.info("【WeComSheet】表头读取完成, sheetId={}, 列数={}", sheetId, titles.size());
        return titles;
    }

    @Override
    public List<WeComSheetCellFormat> getRangeCellFormats(String docId, String sheetId, int startRow, int columnCount) {
        int columns = Math.max(1, columnCount);
        int rowNumber = startRow + 1;
        String range = toColumnName(0) + rowNumber + ":" + toColumnName(columns - 1) + rowNumber;
        List<WeComSheetRangeDataResponse.WeComRowData> rows = extractRows(getSheetRangeData(docId, sheetId, range));
        List<WeComSheetRangeDataResponse.WeComCellData> cells =
                rows.isEmpty() || rows.getFirst().getValues() == null ? List.of() : rows.getFirst().getValues();
        List<WeComSheetCellFormat> formats = new ArrayList<>(columns);
        for (int i = 0; i < columns; i++) {
            formats.add(i < cells.size() && cells.get(i) != null ? cells.get(i).getCellFormat() : null);
        }
        log.info("【WeComSheet】单元格样式读取完成, sheetId={}, row={}, 含样式列数={}", sheetId, startRow, formats.stream().filter(Objects::nonNull).count());
        return formats;
    }

    /**
     * 提取区域数据响应中的行列表
     */
    private static List<WeComSheetRangeDataResponse.WeComRowData> extractRows(WeComSheetRangeDataResponse response) {
        if (response == null || response.getGridData() == null || response.getGridData().getRows() == null) {
            return List.of();
        }
        return response.getGridData().getRows();
    }

    /**
     * 判断一行是否存在非空文本（null 行、无单元格或全部空白均视为空行）
     */
    private static boolean isNonEmptyRow(WeComSheetRangeDataResponse.WeComRowData row) {
        if (row == null || row.getValues() == null) {
            return false;
        }
        for (WeComSheetRangeDataResponse.WeComCellData cell : row.getValues()) {
            if (cell != null && cell.getCellValue() != null && StringUtils.hasText(cell.getCellValue().getText())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 列编号转 A1 表示法列名（0 → A，25 → Z，26 → AA）
     */
    private static String toColumnName(int columnIndex) {
        StringBuilder name = new StringBuilder();
        int index = columnIndex;
        while (index >= 0) {
            name.insert(0, (char) ('A' + index % 26));
            index = index / 26 - 1;
        }
        return name.toString();
    }

    private String resolveAccessToken() {
        WeComAppConfig appConfig = weComProperties.findSelfBuiltApp()
                .orElseThrow(() -> new BizException(ResultCode.PARAM_INVALID, "未配置企微自建应用（wecom.apps）"));
        log.debug("【WeComSheet】使用自建应用鉴权, corpid={}, appKey={}", appConfig.getCorpid(), appConfig.getAppKey());
        return weComTokenManager.getAccessToken(appConfig.getCorpid(), appConfig.getAppKey());
    }

    private <T> T execute(String action, SheetCall<T> call) {
        try {
            return call.run();
        } catch (BizException e) {
            log.info("【WeComSheet】编排层{}终止, reason={}", action, e.getMessage());
            log.error("【WeComSheet】编排层{}失败, errCode={}, errMsg={}", action, e.getCode(), e.getMessage());
            throw e;
        } catch (RestClientException e) {
            log.info("【WeComSheet】编排层{}终止, reason={}", action, e.getMessage());
            log.error("【WeComSheet】编排层{} HTTP 异常", action, e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "企业微信在线表格" + action + "超时", e);
        } catch (Exception e) {
            log.info("【WeComSheet】编排层{}终止, reason={}", action, e.getMessage());
            log.error("【WeComSheet】编排层{}发生未知异常", action, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "企业微信在线表格" + action + "失败", e);
        }
    }

    @FunctionalInterface
    private interface SheetCall<T> {
        T run();
    }
}
