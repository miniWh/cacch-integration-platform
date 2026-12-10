package com.cacch.integration.manager.heart.api.impl;

import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartOrderConstants;
import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.constant.wecom.WeComSheetConstants;
import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.dto.heart.HeartOrderCreateResult;
import com.cacch.integration.common.dto.heart.HeartOrderItemSubmitResult;
import com.cacch.integration.common.dto.heart.HeartSheetLayout;
import com.cacch.integration.common.dto.heart.HeartSheetOrderRow;
import com.cacch.integration.common.event.heart.HeartPoSheetWriteFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetProperty;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse.WeComCellData;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse.WeComCellValue;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse.WeComRowData;
import com.cacch.integration.manager.heart.api.IHeartOrderCommitManager;
import com.cacch.integration.manager.wecom.api.IWeComSheetManager;
import com.cacch.integration.service.heart.api.IHeartOrderCommitService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Heart 订单提交编排实现
 *
 * <p>扫描「待建订单」在线表格：全部明细行均为「已确认」或「建单处理」的 PO 落库后认领，
 * 依次补全 CRM 字段并调用新增合同接口，结果回写表格；全部明细行均为「已建单」的 PO 先追加到
 * 「已建订单」子表，再从「待建订单」物理删除。通过库内认领避免同一订单被多个定时任务重复处理。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeartOrderCommitManagerImpl implements IHeartOrderCommitManager {

    private static final String LOG_BIZ = HeartOrderLogConstants.LOG_BIZ;

    /**
     * 轮次标识格式，用于认领令牌与告警去重
     */
    private static final DateTimeFormatter ROUND_ID_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    /**
     * 「建单时间」列写入格式
     */
    private static final DateTimeFormatter ORDER_CREATED_TIME_FORMATTER =
            DateTimeFormatter.ofPattern(HeartOrderConstants.ORDER_CREATED_TIME_PATTERN);

    /**
     * 阶段：提交（落库、补全字段、建单、回写）
     */
    private static final String STAGE_SUBMIT = "提交";

    /**
     * 阶段：搬移（已建订单搬移）
     */
    private static final String STAGE_MOVE = "搬移";

    /**
     * 搬移串行锁：追加「已建订单」与删除「待建订单」行会引起行号偏移，同一进程内不允许并行搬移
     */
    private final ReentrantLock moveLock = new ReentrantLock();

    private final HeartProperties heartProperties;

    private final IWeComSheetManager weComSheetManager;

    private final IHeartOrderCommitService heartOrderCommitService;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public HeartOrderBatchSubmitResult commitOrder() {
        String roundId = LocalDateTime.now().format(ROUND_ID_FORMATTER);
        log.info("【{}】收到 Heart 订单提交请求, roundId={}", LOG_BIZ, roundId);
        List<HeartOrderItemSubmitResult> items = new ArrayList<>();
        // 本轮建单成功的 PO 及其认领令牌：搬移完成前保持认领，避免被其他任务重复处理
        Map<String, String> createdClaims = new LinkedHashMap<>();
        try {
            HeartSheetLayout sheet = readSheet(HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER);
            for (Map.Entry<String, List<HeartSheetOrderRow>> entry : groupByPo(readRows(sheet, sheet.columnCount())).entrySet()) {
                String poNo = entry.getKey();
                List<HeartSheetOrderRow> poRows = entry.getValue();
                if (!isSubmitCandidate(poRows)) {
                    if (!allStatus(poRows, HeartOrderConstants.ORDER_STATUS_CREATED)) {
                        if (hasInconsistentStatus(poRows)) {
                            log.info("【{}】同一 PO 明细订单状态不一致, 不提交, roundId={}, poNo={}, 明细行数={}, 行状态={}",
                                    LOG_BIZ, roundId, poNo, poRows.size(), describeStatusByRow(poRows));
                        } else {
                            log.info("【{}】PO 订单状态不满足提交条件, 跳过, roundId={}, poNo={}, 明细行数={}, 订单状态={}",
                                    LOG_BIZ, roundId, poNo, poRows.size(), distinctStatuses(poRows));
                        }
                    }
                    continue;
                }
                items.add(commitPo(roundId, sheet, poNo, poRows, createdClaims));
            }
            items.addAll(moveCreatedOrders(roundId, createdClaims));
        } catch (Exception e) {
            log.error("【{}】Heart 订单提交流程异常, roundId={}", LOG_BIZ, roundId, e);
            applicationEventPublisher.publishEvent(
                    new HeartPoSheetWriteFailedEvent(roundId, null, STAGE_SUBMIT, e.getMessage()));
            if (e instanceof BizException bizException) {
                throw bizException;
            }
            throw new BizException(ResultCode.INTEGRATION_ERROR, "Heart 订单提交流程异常: " + e.getMessage(), e);
        } finally {
            releaseClaims(createdClaims);
        }
        return buildResult(items);
    }

    /**
     * 判断 PO 是否为提交候选：全部明细行均为「已确认」或均为「建单处理」
     *
     * <p>「建单处理」的 PO 仍受库内认领约束，其他任务持有未超时的认领时不会被重复处理。</p>
     *
     * @param poRows 同一 PO 的全部明细行
     * @return 是提交候选返回 {@code true}
     */
    private boolean isSubmitCandidate(List<HeartSheetOrderRow> poRows) {
        return allStatus(poRows, HeartOrderConstants.ORDER_STATUS_CONFIRMED)
                || allStatus(poRows, HeartOrderConstants.ORDER_STATUS_PROCESSING);
    }

    /**
     * 提交单个 PO：落库 → 认领 → 补全 CRM 字段并建单 → 回写表格
     *
     * @param roundId       轮次标识
     * @param sheet         「待建订单」子表布局
     * @param poNo          PO 号
     * @param poRows        同一 PO 的全部明细行
     * @param createdClaims 本轮建单成功的 PO 认领令牌，建单成功后写入
     * @return 单条提交结果
     */
    private HeartOrderItemSubmitResult commitPo(String roundId, HeartSheetLayout sheet, String poNo,
                                                List<HeartSheetOrderRow> poRows, Map<String, String> createdClaims) {
        String claimToken = roundId + ":" + poNo;
        Long poId = heartOrderCommitService.findPoId(poNo);
        boolean claimed = false;
        String cacPoNo = poRows.getFirst().cell(HeartOrderConstants.SHEET_COL_CAC_PO);
        try {
            // 已落库的 PO 先认领：其他任务持有未超时的认领时跳过，避免重复落库与建单
            if (poId != null) {
                if (!heartOrderCommitService.tryClaim(poId, claimToken)) {
                    log.info("【{}】PO 正在由其他任务处理, 跳过提交, roundId={}, poId={}, poNo={}",
                            LOG_BIZ, roundId, poId, poNo);
                    return new HeartOrderItemSubmitResult(poId, poNo,
                            HeartOrderConstants.SUBMIT_STATUS_SKIPPED, "PO 正在由其他任务处理，跳过", cacPoNo, null);
                }
                claimed = true;
            }
            poId = heartOrderCommitService.upsertFromSheet(poRows);
            if (!claimed) {
                claimed = heartOrderCommitService.tryClaim(poId, claimToken);
                if (!claimed) {
                    log.info("【{}】PO 已被其他任务抢先认领, 跳过提交, roundId={}, poId={}, poNo={}",
                            LOG_BIZ, roundId, poId, poNo);
                    return new HeartOrderItemSubmitResult(poId, poNo,
                            HeartOrderConstants.SUBMIT_STATUS_SKIPPED, "PO 正在由其他任务处理，跳过", cacPoNo, null);
                }
            }
            LocalDateTime orderTime = LocalDateTime.now();
            HeartOrderCreateResult result = heartOrderCommitService.completeAndCreate(roundId, poId, claimToken, orderTime);
            boolean created = (result.success() && !result.skipped())
                    || (result.skipped() && StringUtils.hasText(result.crmContractNo()));
            if (created) {
                // 建单成功：保持认领直到搬移完成
                writeBackSafely(roundId, sheet, poRows, HeartOrderConstants.ORDER_STATUS_CREATED, "",
                        orderTime.format(ORDER_CREATED_TIME_FORMATTER));
                createdClaims.put(poNo, claimToken);
                return new HeartOrderItemSubmitResult(poId, poNo, HeartOrderConstants.SUBMIT_STATUS_SUCCESS,
                        "建单成功", cacPoNo, result.crmContractNo());
            }
            if (result.skipped()) {
                log.info("【{}】PO 建单跳过, 不回写表格, roundId={}, poId={}, poNo={}, message={}",
                        LOG_BIZ, roundId, poId, poNo, result.message());
                return new HeartOrderItemSubmitResult(poId, poNo, HeartOrderConstants.SUBMIT_STATUS_SKIPPED,
                        result.message(), cacPoNo, null);
            }
            writeBackSafely(roundId, sheet, poRows, HeartOrderConstants.ORDER_STATUS_CREATE_FAILED,
                    result.message(), "");
            return new HeartOrderItemSubmitResult(poId, poNo, HeartOrderConstants.SUBMIT_STATUS_FAILED,
                    result.message(), cacPoNo, null);
        } catch (BizException e) {
            log.error("【{}】PO 提交失败, roundId={}, poId={}, poNo={}, error={}", LOG_BIZ, roundId, poId, poNo, e.getMessage());
            return new HeartOrderItemSubmitResult(poId, poNo, HeartOrderConstants.SUBMIT_STATUS_FAILED,
                    e.getMessage(), cacPoNo, null);
        } finally {
            // 建单成功的 PO 保持认领直到搬移完成，其余情况释放认领
            if (claimed && !createdClaims.containsKey(poNo)) {
                heartOrderCommitService.releaseClaim(poId, claimToken);
            }
        }
    }

    /**
     * 回写同一 PO 的明细行：在「订单状态」「失败原因」「建单时间」列跨度内整段写入，中间列回填原值
     *
     * @param sheet            「待建订单」子表布局
     * @param poRows           同一 PO 的全部明细行
     * @param orderStatus      订单状态
     * @param failReason       失败原因，空串表示清空
     * @param orderCreatedTime 建单时间文本，空串表示清空
     */
    private void writeBack(HeartSheetLayout sheet, List<HeartSheetOrderRow> poRows, String orderStatus,
                           String failReason, String orderCreatedTime) {
        int statusCol = sheet.columnIndex(HeartOrderConstants.SHEET_COL_ORDER_STATUS);
        if (statusCol < 0) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, "待建订单子表缺少「订单状态」列");
        }
        int failCol = sheet.columnIndex(HeartOrderConstants.SHEET_COL_FAIL_REASON);
        int timeCol = sheet.columnIndex(HeartOrderConstants.SHEET_COL_ORDER_CREATED_TIME);
        int startCol = statusCol;
        int endCol = statusCol;
        if (failCol >= 0) {
            startCol = Math.min(startCol, failCol);
            endCol = Math.max(endCol, failCol);
        }
        if (timeCol >= 0) {
            startCol = Math.min(startCol, timeCol);
            endCol = Math.max(endCol, timeCol);
        }
        int width = endCol - startCol + 1;
        for (List<HeartSheetOrderRow> run : splitContiguousRows(poRows)) {
            List<List<String>> values = new ArrayList<>(run.size());
            for (HeartSheetOrderRow row : run) {
                List<String> line = new ArrayList<>(width);
                for (int col = startCol; col <= endCol; col++) {
                    String value;
                    if (col == statusCol) {
                        value = orderStatus;
                    } else if (col == failCol) {
                        value = failReason;
                    } else if (col == timeCol) {
                        value = orderCreatedTime;
                    } else {
                        value = row.cell(sheet.titles().get(col));
                    }
                    line.add(value == null ? "" : value);
                }
                values.add(line);
            }
            writeRows(sheet, run.getFirst().rowIndex(), startCol, values);
        }
    }

    /**
     * 回写失败时告警但不影响建单结果，库内订单状态为准，由后续轮次重新回写或人工处理
     */
    private void writeBackSafely(String roundId, HeartSheetLayout sheet, List<HeartSheetOrderRow> poRows,
                                 String orderStatus, String failReason, String orderCreatedTime) {
        try {
            writeBack(sheet, poRows, orderStatus, failReason, orderCreatedTime);
        } catch (Exception e) {
            String poNo = poRows.getFirst().cell(HeartOrderConstants.SHEET_COL_PO);
            log.error("【{}】待建订单表格回写失败, roundId={}, poNo={}, orderStatus={}",
                    LOG_BIZ, roundId, poNo, orderStatus, e);
            applicationEventPublisher.publishEvent(
                    new HeartPoSheetWriteFailedEvent(roundId, poNo, STAGE_SUBMIT, e.getMessage()));
        }
    }

    /**
     * 按企微在线表格单次写入上限分批写入
     *
     * @param sheet    目标子表布局
     * @param startRow 起始行（0 基，含表头行）
     * @param startCol 起始列（0 基）
     * @param values   行数据，每行列数一致
     */
    private void writeRows(HeartSheetLayout sheet, int startRow, int startCol, List<List<String>> values) {
        int width = Math.max(1, values.getFirst().size());
        int rowsPerBatch = Math.max(1, Math.min(WeComSheetConstants.UPDATE_MAX_ROWS,
                WeComSheetConstants.UPDATE_MAX_CELLS / width));
        for (int offset = 0; offset < values.size(); offset += rowsPerBatch) {
            weComSheetManager.updateRange(sheet.docId(), sheet.sheetId(), startRow + offset, startCol,
                    values.subList(offset, Math.min(offset + rowsPerBatch, values.size())), null);
        }
    }

    /**
     * 将「待建订单」中全部明细行均为「已建单」的 PO 搬移到「已建订单」子表，并从「待建订单」物理删除
     *
     * <p>按行号自底向上搬移，删除行不影响上方待搬移的行号；搬移失败不影响建单结果，
     * 告警后由后续轮次或人工处理。</p>
     *
     * @param roundId       轮次标识
     * @param createdClaims 本轮建单成功的 PO 认领令牌
     * @return 搬移结果明细
     */
    private List<HeartOrderItemSubmitResult> moveCreatedOrders(String roundId, Map<String, String> createdClaims) {
        List<HeartOrderItemSubmitResult> items = new ArrayList<>();
        if (!moveLock.tryLock()) {
            log.info("【{}】已有订单提交任务正在搬移已建订单, 本轮跳过搬移, roundId={}", LOG_BIZ, roundId);
            return items;
        }
        try {
            HeartSheetLayout pendingSheet = readSheet(HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER);
            Map<String, List<HeartSheetOrderRow>> createdGroups = new LinkedHashMap<>();
            for (Map.Entry<String, List<HeartSheetOrderRow>> entry
                    : groupByPo(readRows(pendingSheet, pendingSheet.columnCount())).entrySet()) {
                if (allStatus(entry.getValue(), HeartOrderConstants.ORDER_STATUS_CREATED)) {
                    createdGroups.put(entry.getKey(), entry.getValue());
                }
            }
            if (createdGroups.isEmpty()) {
                log.info("【{}】待建订单无已建单数据, 无需搬移, roundId={}", LOG_BIZ, roundId);
                return items;
            }
            HeartSheetLayout createdSheet = readSheet(HeartOrderConstants.SMART_SHEET_TITLE_CREATED_ORDER);
            int createdPoCol = createdSheet.columnIndex(HeartOrderConstants.SHEET_COL_PO);
            if (createdPoCol < 0) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, "已建订单子表缺少「PO」列");
            }
            Set<String> existingPoNos = new HashSet<>();
            for (HeartSheetOrderRow row : readRows(createdSheet, createdPoCol + 1)) {
                existingPoNos.add(row.cell(HeartOrderConstants.SHEET_COL_PO));
            }
            int nextRow = createdSheet.lastNonEmptyRow() + 1;
            // 自底向上搬移：先删除下方行不影响上方待搬移 PO 的行号
            List<String> poNos = new ArrayList<>(createdGroups.keySet());
            Collections.reverse(poNos);
            for (String poNo : poNos) {
                List<HeartSheetOrderRow> poRows = createdGroups.get(poNo);
                Long poId = heartOrderCommitService.findPoId(poNo);
                if (poId == null) {
                    alertSheetWriteFailed(roundId, poNo, "表格订单状态为已建单, 但库内不存在该 PO");
                    continue;
                }
                String claimToken = createdClaims.get(poNo);
                boolean createdThisRound = claimToken != null;
                if (claimToken == null) {
                    // 往轮建单成功的 PO：重新认领，其他任务持有未超时的认领时跳过
                    claimToken = roundId + ":move:" + poNo;
                    if (!heartOrderCommitService.tryClaim(poId, claimToken)) {
                        log.info("【{}】已建订单 PO 正在由其他任务处理, 跳过搬移, roundId={}, poId={}, poNo={}",
                                LOG_BIZ, roundId, poId, poNo);
                        continue;
                    }
                }
                try {
                    movePo(pendingSheet, createdSheet, nextRow, poRows, existingPoNos.contains(poNo));
                } finally {
                    heartOrderCommitService.releaseClaim(poId, claimToken);
                    createdClaims.remove(poNo);
                }
                nextRow += poRows.size();
                existingPoNos.add(poNo);
                if (!createdThisRound) {
                    // 本轮建单成功的 PO 已有「建单成功」明细，不重复记录搬移结果
                    items.add(new HeartOrderItemSubmitResult(poId, poNo, HeartOrderConstants.SUBMIT_STATUS_SUCCESS,
                            "已搬移至已建订单", poRows.getFirst().cell(HeartOrderConstants.SHEET_COL_CAC_PO), null));
                }
            }
        } catch (Exception e) {
            alertSheetWriteFailed(roundId, null, e.getMessage());
            return items;
        } finally {
            moveLock.unlock();
        }
        return items;
    }

    /**
     * 搬移单个 PO：先按「已建订单」表头列名追加数据，再删除「待建订单」中对应的明细行
     *
     * @param pendingSheet         「待建订单」子表布局
     * @param createdSheet         「已建订单」子表布局
     * @param startRow             「已建订单」追加起始行（0 基，含表头行）
     * @param poRows               同一 PO 的全部明细行
     * @param existsInCreatedSheet 「已建订单」是否已存在该 PO
     */
    private void movePo(HeartSheetLayout pendingSheet, HeartSheetLayout createdSheet, int startRow,
                        List<HeartSheetOrderRow> poRows, boolean existsInCreatedSheet) {
        String poNo = poRows.getFirst().cell(HeartOrderConstants.SHEET_COL_PO);
        if (existsInCreatedSheet) {
            // 往轮已写入「已建订单」但删除源行失败：避免重复写入，仅删除源行
            log.info("【{}】已建订单子表已存在该 PO, 仅删除待建订单行, poNo={}", LOG_BIZ, poNo);
        } else {
            List<List<String>> values = new ArrayList<>(poRows.size());
            for (HeartSheetOrderRow row : poRows) {
                List<String> line = new ArrayList<>(createdSheet.columnCount());
                for (String title : createdSheet.titles()) {
                    String value = row.cell(title);
                    line.add(value == null ? "" : value);
                }
                values.add(line);
            }
            writeRows(createdSheet, startRow, 0, values);
        }
        // 连续行合并为一段删除，服务层按起始行自底向上执行
        List<int[]> ranges = new ArrayList<>();
        for (List<HeartSheetOrderRow> run : splitContiguousRows(poRows)) {
            ranges.add(new int[]{run.getFirst().rowIndex(), run.size()});
        }
        weComSheetManager.deleteRows(pendingSheet.docId(), pendingSheet.sheetId(), ranges);
        log.info("【{}】PO 已搬移至已建订单, poNo={}, 搬移行数={}", LOG_BIZ, poNo, poRows.size());
    }

    /**
     * 搬移阶段表格处理失败告警
     *
     * @param roundId 轮次标识
     * @param poNo    PO 号，整轮失败时为 {@code null}
     * @param reason  失败原因
     */
    private void alertSheetWriteFailed(String roundId, String poNo, String reason) {
        log.error("【{}】Heart 订单表格处理失败需人工介入, roundId={}, poNo={}, stage={}, reason={}",
                LOG_BIZ, roundId, poNo, STAGE_MOVE, reason);
        applicationEventPublisher.publishEvent(new HeartPoSheetWriteFailedEvent(roundId, poNo, STAGE_MOVE, reason));
    }

    /**
     * 按子表标题读取在线表格子表布局
     *
     * @param title 子表标题
     * @return 子表布局（文档 ID、子表 ID、表头、最后非空行）
     * @throws BizException 文档未配置、子表不存在或读取失败时抛出
     */
    private HeartSheetLayout readSheet(String title) {
        String docId = heartProperties.getSmartSheet() == null ? null : heartProperties.getSmartSheet().getDocId();
        if (!StringUtils.hasText(docId)) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, "未配置 heart.smart-sheet.doc-id");
        }
        try {
            WeComSheetPropertiesResponse propertiesResponse = weComSheetManager.getSheetProperties(docId);
            List<WeComSheetProperty> sheetList = propertiesResponse == null || propertiesResponse.getProperties() == null
                    ? List.of() : propertiesResponse.getProperties();
            WeComSheetProperty targetSheet = sheetList.stream()
                    .filter(sheet -> sheet.getTitle() != null && title.equals(sheet.getTitle().trim()))
                    .findFirst()
                    .orElseThrow(() -> new BizException(ResultCode.INTEGRATION_ERROR,
                            "未找到标题为「" + title + "」的子表"));
            int rowCount = targetSheet.getRowCount() == null ? 0 : targetSheet.getRowCount();
            int columnCount = targetSheet.getColumnCount() == null ? 0 : targetSheet.getColumnCount();
            if (columnCount < 1) {
                throw new BizException(ResultCode.INTEGRATION_ERROR,
                        "子表列数为 0, title=" + title + ", sheetId=" + targetSheet.getSheetId());
            }
            List<String> titles = weComSheetManager.getHeaderTitles(docId, targetSheet.getSheetId(), columnCount);
            int lastNonEmptyRow = weComSheetManager.resolveLastNonEmptyRow(
                    docId, targetSheet.getSheetId(), rowCount, columnCount);
            log.info("【{}】订单表格子表读取完成, title={}, sheetId={}, 行数={}, 列数={}, 最后非空行={}",
                    LOG_BIZ, title, targetSheet.getSheetId(), rowCount, columnCount, lastNonEmptyRow);
            return new HeartSheetLayout(docId, targetSheet.getSheetId(), rowCount, columnCount, titles, lastNonEmptyRow);
        } catch (BizException e) {
            log.error("【{}】订单表格子表读取失败, title={}, error={}", LOG_BIZ, title, e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("【{}】订单表格子表读取异常, title={}", LOG_BIZ, title, e);
            throw new BizException(ResultCode.INTEGRATION_ERROR, "读取在线表格子表异常: " + title + ", " + e.getMessage(), e);
        }
    }

    /**
     * 读取子表数据行（不含表头），按企微在线表格单次读取上限分块
     *
     * @param sheet 子表布局
     * @param width 读取列数，从第一列起
     * @return 数据行，行号为 0 基（含表头行），全空行已跳过
     * @throws BizException 子表缺少「PO」列时抛出
     */
    private List<HeartSheetOrderRow> readRows(HeartSheetLayout sheet, int width) {
        List<HeartSheetOrderRow> rows = new ArrayList<>();
        if (sheet.lastNonEmptyRow() < 1) {
            log.info("【{}】订单表格子表无数据行, sheetId={}", LOG_BIZ, sheet.sheetId());
            return rows;
        }
        int columnCount = Math.max(1, Math.min(width, Math.min(sheet.columnCount(), WeComSheetConstants.UPDATE_MAX_COLUMNS)));
        int endCol = columnCount - 1;
        int chunk = Math.max(1, Math.min(WeComSheetConstants.UPDATE_MAX_ROWS,
                WeComSheetConstants.UPDATE_MAX_CELLS / columnCount));
        for (int start = 1; start <= sheet.lastNonEmptyRow(); start += chunk) {
            int end = Math.min(start + chunk - 1, sheet.lastNonEmptyRow());
            // 读取范围为 A1 格式（1 基）：表头为第 1 行，数据从第 2 行开始
            String range = toColumnName(0) + (start + 1) + ":" + toColumnName(endCol) + (end + 1);
            WeComSheetRangeDataResponse response = weComSheetManager.getSheetRangeData(sheet.docId(), sheet.sheetId(), range);
            List<WeComRowData> dataRows = response == null || response.getGridData() == null
                    || response.getGridData().getRows() == null ? List.of() : response.getGridData().getRows();
            for (int i = 0; i < dataRows.size(); i++) {
                WeComRowData dataRow = dataRows.get(i);
                List<WeComCellData> cells = dataRow == null || dataRow.getValues() == null
                        ? List.of() : dataRow.getValues();
                Map<String, String> cellsByTitle = new LinkedHashMap<>();
                boolean nonEmpty = false;
                for (int c = 0; c < cells.size() && c <= endCol; c++) {
                    String text = cellText(cells.get(c));
                    if (StringUtils.hasText(text)) {
                        nonEmpty = true;
                    }
                    cellsByTitle.put(sheet.titles().get(c), text);
                }
                if (nonEmpty) {
                    rows.add(new HeartSheetOrderRow(start + i, cellsByTitle));
                }
            }
        }
        return rows;
    }

    /**
     * 取单元格文本：优先单元格值，其次链接文本
     *
     * @param cell 单元格数据
     * @return 单元格文本，空单元格返回 {@code null}
     */
    private String cellText(WeComCellData cell) {
        WeComCellValue value = cell == null ? null : cell.getCellValue();
        if (value == null) {
            return null;
        }
        if (StringUtils.hasText(value.getText())) {
            return value.getText().trim();
        }
        return value.getLink() == null ? null : value.getLink().getText();
    }

    /**
     * 按 PO 号分组，PO 号为空的行跳过
     *
     * @param rows 数据行
     * @return PO 号到全部明细行的映射，保持行顺序
     */
    private Map<String, List<HeartSheetOrderRow>> groupByPo(List<HeartSheetOrderRow> rows) {
        Map<String, List<HeartSheetOrderRow>> groups = new LinkedHashMap<>();
        for (HeartSheetOrderRow row : rows) {
            String poNo = row.cell(HeartOrderConstants.SHEET_COL_PO);
            if (!StringUtils.hasText(poNo)) {
                log.info("【{}】订单表格行 PO 号为空, 跳过, 行号={}", LOG_BIZ, row.rowIndex());
                continue;
            }
            groups.computeIfAbsent(poNo, key -> new ArrayList<>()).add(row);
        }
        return groups;
    }

    /**
     * 将同一 PO 的明细行拆分为连续行段
     *
     * @param poRows 同一 PO 的全部明细行
     * @return 连续行段列表
     */
    private List<List<HeartSheetOrderRow>> splitContiguousRows(List<HeartSheetOrderRow> poRows) {
        List<List<HeartSheetOrderRow>> runs = new ArrayList<>();
        List<HeartSheetOrderRow> current = new ArrayList<>();
        int lastRowIndex = Integer.MIN_VALUE;
        for (HeartSheetOrderRow row : poRows) {
            if (row.rowIndex() != lastRowIndex + 1 && !current.isEmpty()) {
                runs.add(current);
                current = new ArrayList<>();
            }
            current.add(row);
            lastRowIndex = row.rowIndex();
        }
        if (!current.isEmpty()) {
            runs.add(current);
        }
        return runs;
    }

    /**
     * 判断同一 PO 的全部明细行订单状态是否一致
     *
     * @param poRows 同一 PO 的全部明细行
     * @param status 目标订单状态
     * @return 全部一致返回 {@code true}
     */
    private boolean allStatus(List<HeartSheetOrderRow> poRows, String status) {
        for (HeartSheetOrderRow row : poRows) {
            if (!status.equals(row.cell(HeartOrderConstants.SHEET_COL_ORDER_STATUS))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 汇总同一 PO 明细行的订单状态，用于日志
     *
     * @param poRows 同一 PO 的全部明细行
     * @return 去重后的订单状态集合文本
     */
    private String distinctStatuses(List<HeartSheetOrderRow> poRows) {
        return poRows.stream().map(row -> row.cell(HeartOrderConstants.SHEET_COL_ORDER_STATUS))
                .collect(Collectors.toSet()).toString();
    }

    /**
     * 判断同一 PO 的明细行订单状态是否不一致
     *
     * @param poRows 同一 PO 的全部明细行
     * @return 存在两种及以上状态返回 {@code true}（空值视为一种状态）
     */
    private boolean hasInconsistentStatus(List<HeartSheetOrderRow> poRows) {
        return poRows.stream().map(row -> row.cell(HeartOrderConstants.SHEET_COL_ORDER_STATUS))
                .collect(Collectors.toSet()).size() > 1;
    }

    /**
     * 按表格行顺序拼接每一行的订单状态，用于日志定位
     *
     * @param poRows 同一 PO 的全部明细行
     * @return 形如「第2行=已确认, 第3行=待确认」的状态明细
     */
    private String describeStatusByRow(List<HeartSheetOrderRow> poRows) {
        return poRows.stream()
                .map(row -> {
                    String status = row.cell(HeartOrderConstants.SHEET_COL_ORDER_STATUS);
                    return "第" + (row.rowIndex() + 1) + "行=" + (StringUtils.hasText(status) ? status : "空");
                })
                .collect(Collectors.joining(", "));
    }

    /**
     * 释放本轮建单成功 PO 尚未处理的认领
     *
     * @param createdClaims PO 号到认领令牌的映射
     */
    private void releaseClaims(Map<String, String> createdClaims) {
        for (Map.Entry<String, String> entry : createdClaims.entrySet()) {
            Long poId = heartOrderCommitService.findPoId(entry.getKey());
            if (poId != null) {
                heartOrderCommitService.releaseClaim(poId, entry.getValue());
            }
        }
        createdClaims.clear();
    }

    /**
     * 列号转 A1 格式列名（0 基：0 → A，26 → AA）
     *
     * @param column 列号
     * @return 列名
     */
    private String toColumnName(int column) {
        StringBuilder builder = new StringBuilder();
        int remaining = column;
        while (remaining >= 0) {
            builder.insert(0, (char) ('A' + remaining % 26));
            remaining = remaining / 26 - 1;
        }
        return builder.toString();
    }

    /**
     * 组装批量提交结果
     *
     * @param items 单条提交结果
     * @return 批量提交结果
     */
    private HeartOrderBatchSubmitResult buildResult(List<HeartOrderItemSubmitResult> items) {
        int successCount = (int) items.stream()
                .filter(item -> HeartOrderConstants.SUBMIT_STATUS_SUCCESS.equals(item.status())).count();
        int failedCount = (int) items.stream()
                .filter(item -> HeartOrderConstants.SUBMIT_STATUS_FAILED.equals(item.status())).count();
        String status;
        String message;
        if (items.isEmpty()) {
            status = HeartOrderConstants.SUBMIT_STATUS_NO_DATA;
            message = "无待提交的已确认订单";
        } else if (successCount == 0 && failedCount == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_SKIPPED;
            message = "订单均由其他任务处理中, 本轮未提交";
        } else if (failedCount == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_SUCCESS;
            message = "订单提交完成";
        } else if (successCount == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_FAILED;
            message = "订单提交全部失败";
        } else {
            status = HeartOrderConstants.SUBMIT_STATUS_PARTIAL;
            message = "订单提交部分失败";
        }
        return new HeartOrderBatchSubmitResult(status, message, items.size(), successCount, failedCount, false, items);
    }
}
