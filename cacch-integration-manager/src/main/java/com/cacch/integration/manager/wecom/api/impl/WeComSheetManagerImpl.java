package com.cacch.integration.manager.wecom.api.impl;

import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.constant.wecom.WeComSheetConstants;
import com.cacch.integration.common.dto.wecom.WeComSheetData;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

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
                            WeComSheetCellFormat cellFormat) {
        execute("修改表格内容", () -> {
            // 未显式指定样式时统一套用默认文字样式（宋体、10 号字）
            WeComSheetCellFormat format = cellFormat == null ? buildDefaultCellFormat() : cellFormat;
            weComSheetService.updateRange(resolveAccessToken(), docId, sheetId, startRow, startColumn, rows, format);
            return null;
        });
    }

    @Override
    public void updateRangeWithRowFormats(String docId, String sheetId, int startRow, int startColumn,
                                          List<List<String>> rows, List<WeComSheetCellFormat> rowCellFormats) {
        execute("修改表格内容", () -> {
            List<List<String>> targetRows = rows == null ? List.of() : rows;
            // 未显式指定样式的行统一套用默认文字样式（宋体、10 号字）
            List<WeComSheetCellFormat> formats = new ArrayList<>(targetRows.size());
            for (int i = 0; i < targetRows.size(); i++) {
                WeComSheetCellFormat format = rowCellFormats == null ? null : rowCellFormats.get(i);
                formats.add(format == null ? buildDefaultCellFormat() : format);
            }
            weComSheetService.updateRangeWithRowFormats(resolveAccessToken(), docId, sheetId, startRow, startColumn, targetRows, formats);
            return null;
        });
    }

    /**
     * 构建写入单元格的默认文字样式（宋体、10 号字）
     *
     * <p>在线表格接口仅支持设置文字样式，居中、边框、背景色无法通过接口设置。</p>
     *
     * @return 默认单元格样式
     */
    private static WeComSheetCellFormat buildDefaultCellFormat() {
        WeComSheetCellFormat.WeComSheetTextFormat textFormat = new WeComSheetCellFormat.WeComSheetTextFormat();
        textFormat.setFont(WeComSheetConstants.DEFAULT_FONT);
        textFormat.setFontSize(WeComSheetConstants.DEFAULT_FONT_SIZE);
        WeComSheetCellFormat cellFormat = new WeComSheetCellFormat();
        cellFormat.setTextFormat(textFormat);
        return cellFormat;
    }

    @Override
    public void deleteRows(String docId, String sheetId, List<int[]> rowRanges, String dimension) {
        execute("删除表格行", () -> {
            // 自底向上删除：先删行号大的行段，前面的行段行号不受影响
            List<int[]> sorted = new ArrayList<>(rowRanges == null ? List.of() : rowRanges);
            sorted.sort(Comparator.comparingInt(range -> range[0]));
            for (int index = 1; index < sorted.size(); index++) {
                int[] previous = sorted.get(index - 1);
                int[] current = sorted.get(index);
                if (previous[0] + previous[1] > current[0]) {
                    throw new BizException(ResultCode.PARAM_INVALID, "企业微信在线表格删除表格行行段重叠");
                }
            }
            List<int[]> bottomUp = new ArrayList<>(sorted);
            Collections.reverse(bottomUp);
            weComSheetService.deleteRows(resolveAccessToken(), docId, sheetId, bottomUp, dimension);
            return null;
        });
    }

    @Override
    public WeComSheetData readWholeSheet(String docId, String sheetId, int rowCount, int columnCount) {
        int columns = Math.max(1, Math.min(columnCount, WeComSheetConstants.UPDATE_MAX_COLUMNS));
        int totalRows = Math.max(1, rowCount);
        int chunkRows = Math.max(1, Math.min(WeComSheetConstants.UPDATE_MAX_ROWS,
                WeComSheetConstants.UPDATE_MAX_CELLS / columns));
        List<List<String>> allRows = new ArrayList<>(totalRows);
        int requestCount = 0;
        for (int start = 0; start < totalRows; start += chunkRows) {
            int end = Math.min(start + chunkRows, totalRows) - 1;
            String range = toColumnName(0) + (start + 1) + ":" + toColumnName(columns - 1) + (end + 1);
            List<WeComSheetRangeDataResponse.WeComRowData> rows = extractRows(getSheetRangeData(docId, sheetId, range));
            requestCount++;
            for (int i = 0; i <= end - start; i++) {
                // 接口可能省略末尾空行，缺失行按空行补齐，保证后续分块的行号不错位
                allRows.add(i < rows.size() ? toCellTexts(rows.get(i), columns) : emptyRow(columns));
            }
        }
        int lastNonEmptyRow = 0;
        for (int i = allRows.size() - 1; i >= 1; i--) {
            if (hasTextRow(allRows.get(i))) {
                lastNonEmptyRow = i;
                break;
            }
        }
        List<List<String>> dataRows = allRows.size() <= 1
                ? List.of() : new ArrayList<>(allRows.subList(1, allRows.size()));
        log.info("【WeComSheet】整表读取完成, sheetId={}, 行数={}, 列数={}, 请求次数={}, 最后非空行={}",
                sheetId, allRows.size(), columns, requestCount, lastNonEmptyRow);
        return new WeComSheetData(lastNonEmptyRow, allRows.getFirst(), dataRows);
    }

    /**
     * 提取一行单元格文本：长度固定为列数，空单元格为 {@code null}
     */
    private static List<String> toCellTexts(WeComSheetRangeDataResponse.WeComRowData row, int columns) {
        List<WeComSheetRangeDataResponse.WeComCellData> cells = row == null || row.getValues() == null
                ? List.of() : row.getValues();
        List<String> texts = new ArrayList<>(columns);
        for (int c = 0; c < columns; c++) {
            texts.add(c < cells.size() ? cellText(cells.get(c)) : null);
        }
        return texts;
    }

    /**
     * 构造一行空文本
     */
    private static List<String> emptyRow(int columns) {
        return new ArrayList<>(Collections.nCopies(columns, null));
    }

    /**
     * 判断一行是否存在非空文本
     */
    private static boolean hasTextRow(List<String> texts) {
        for (String text : texts) {
            if (StringUtils.hasText(text)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 取单元格文本：优先单元格值，其次链接文本
     */
    private static String cellText(WeComSheetRangeDataResponse.WeComCellData cell) {
        WeComSheetRangeDataResponse.WeComCellValue value = cell == null ? null : cell.getCellValue();
        if (value == null) {
            return null;
        }
        if (StringUtils.hasText(value.getText())) {
            return value.getText().trim();
        }
        return value.getLink() == null ? null : value.getLink().getText();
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
