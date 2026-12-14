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
import com.cacch.integration.common.dto.wecom.WeComSheetData;
import com.cacch.integration.common.event.heart.HeartPoSheetWriteFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetCellFormat;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetProperty;
import com.cacch.integration.manager.heart.api.IHeartOrderCommitManager;
import com.cacch.integration.manager.wecom.api.IWeComSheetManager;
import com.cacch.integration.service.heart.api.IHeartOrderCommitService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * 「已建订单」子表，再从「待建订单」删除对应行。通过库内认领避免同一订单被多个定时任务重复处理。</p>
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
            SheetView view = readSheet(HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER);
            HeartSheetLayout sheet = view.layout();
            for (Map.Entry<String, List<HeartSheetOrderRow>> entry : groupByPo(view.rows()).entrySet()) {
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
        writeRows(sheet, startRow, startCol, values, null);
    }

    /**
     * 按企微在线表格单次写入上限分批写入，并统一套用指定单元格样式
     *
     * @param sheet      目标子表布局
     * @param startRow   起始行（0 基，含表头行）
     * @param startCol   起始列（0 基）
     * @param values     行数据，每行列数一致
     * @param cellFormat 单元格样式，为 null 时套用默认文字样式
     */
    private void writeRows(HeartSheetLayout sheet, int startRow, int startCol, List<List<String>> values,
                           WeComSheetCellFormat cellFormat) {
        int width = Math.max(1, values.getFirst().size());
        int rowsPerBatch = Math.max(1, Math.min(WeComSheetConstants.UPDATE_MAX_ROWS,
                WeComSheetConstants.UPDATE_MAX_CELLS / width));
        for (int offset = 0; offset < values.size(); offset += rowsPerBatch) {
            weComSheetManager.updateRange(sheet.docId(), sheet.sheetId(), startRow + offset, startCol,
                    values.subList(offset, Math.min(offset + rowsPerBatch, values.size())), cellFormat);
        }
    }

    /**
     * 构建汇总行单元格样式：默认文字样式（宋体、10 号字）基础上加粗
     *
     * @return 加粗的单元格样式
     */
    private static WeComSheetCellFormat buildSummaryCellFormat() {
        WeComSheetCellFormat.WeComSheetTextFormat textFormat = new WeComSheetCellFormat.WeComSheetTextFormat();
        textFormat.setFont(WeComSheetConstants.DEFAULT_FONT);
        textFormat.setFontSize(WeComSheetConstants.DEFAULT_FONT_SIZE);
        textFormat.setBold(Boolean.TRUE);
        WeComSheetCellFormat cellFormat = new WeComSheetCellFormat();
        cellFormat.setTextFormat(textFormat);
        return cellFormat;
    }

    /**
     * 将「待建订单」中全部明细行均为「已建单」的 PO 搬移到「已建订单」子表，并从「待建订单」删除对应行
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
            SheetView pendingView = readSheet(HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER);
            HeartSheetLayout pendingSheet = pendingView.layout();
            Map<String, List<HeartSheetOrderRow>> createdGroups = new LinkedHashMap<>();
            for (Map.Entry<String, List<HeartSheetOrderRow>> entry
                    : groupByPo(pendingView.rows()).entrySet()) {
                if (allStatus(entry.getValue(), HeartOrderConstants.ORDER_STATUS_CREATED)) {
                    createdGroups.put(entry.getKey(), entry.getValue());
                }
            }
            if (createdGroups.isEmpty()) {
                log.info("【{}】待建订单无已建单数据, 无需搬移, roundId={}", LOG_BIZ, roundId);
                return items;
            }
            SheetView createdView = readSheet(HeartOrderConstants.SMART_SHEET_TITLE_CREATED_ORDER);
            HeartSheetLayout createdSheet = createdView.layout();
            if (createdSheet.columnIndex(HeartOrderConstants.SHEET_COL_PO) < 0) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, "已建订单子表缺少「PO」列");
            }
            Set<String> existingPoNos = new HashSet<>();
            for (HeartSheetOrderRow row : createdView.rows()) {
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
                    movePo(pendingSheet, createdSheet, nextRow, poRows, existingPoNos.contains(poNo),
                            createdView.rows(), pendingView.rows());
                } finally {
                    heartOrderCommitService.releaseClaim(poId, claimToken);
                    createdClaims.remove(poNo);
                }
                // 已存在的 PO 未写入任何行，不推进追加行号，避免中间留空行
                nextRow += existingPoNos.contains(poNo) ? 0 : poRows.size() + 1;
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
     * 搬移单个 PO：先按「已建订单」表头列名追加数据，再删除「待建订单」中对应的明细行与汇总行
     *
     * @param pendingSheet         「待建订单」子表布局
     * @param createdSheet         「已建订单」子表布局
     * @param startRow             「已建订单」追加起始行（0 基，含表头行）
     * @param poRows               同一 PO 的全部明细行
     * @param existsInCreatedSheet 「已建订单」是否已存在该 PO
     * @param createdRows          「已建订单」现有数据行，用于定位已存在 PO 的数据块末行与校验目标行占用
     * @param pendingRows          「待建订单」现有数据行，用于定位该 PO 的汇总行
     */
    private void movePo(HeartSheetLayout pendingSheet, HeartSheetLayout createdSheet, int startRow,
                        List<HeartSheetOrderRow> poRows, boolean existsInCreatedSheet,
                        List<HeartSheetOrderRow> createdRows, List<HeartSheetOrderRow> pendingRows) {
        String poNo = poRows.getFirst().cell(HeartOrderConstants.SHEET_COL_PO);
        if (existsInCreatedSheet) {
            // 往轮已写入「已建订单」但删除源行失败：避免重复写入数据行，仅补写缺失的汇总行后删除源行
            log.info("【{}】已建订单子表已存在该 PO, 不重复写入数据行, poNo={}", LOG_BIZ, poNo);
            appendMissingSummaryRow(createdSheet, createdRows, poNo);
        } else {
            List<List<String>> values = toCreatedSheetValues(createdSheet, poRows);
            // 写入前校验目标行区间未被占用，避免覆盖「已建订单」已有数据
            assertRangeWritable(createdRows, poNo, startRow, values.size() + 1);
            log.info("【{}】写入已建订单数据行, poNo={}, startRow={}, 行数={}", LOG_BIZ, poNo, startRow, values.size());
            writeRows(createdSheet, startRow, 0, values);
            // 每个 PO 数据块下方追加一行汇总，汇总取自刚写入「已建订单」的最终行数据
            List<String> summaryRow = buildSummaryRow(createdSheet, poNo, values);
            log.info("【{}】写入已建订单汇总行, poNo={}, startRow={}, 非空列数={}", LOG_BIZ, poNo,
                    startRow + values.size(), summaryRow.stream().filter(StringUtils::hasText).count());
            writeRows(createdSheet, startRow + values.size(), 0, List.of(summaryRow), buildSummaryCellFormat());
        }
        // 连续行合并为一段删除，服务层按起始序号自底向上执行；rowIndex 为 0 基且含表头行，企微删除序号从 1 开始故加 1
        List<List<HeartSheetOrderRow>> runs = splitContiguousRows(poRows);
        List<int[]> ranges = new ArrayList<>(runs.size());
        boolean summaryDeleted = false;
        for (int i = 0; i < runs.size(); i++) {
            List<HeartSheetOrderRow> run = runs.get(i);
            int size = run.size();
            // 明细段末行的下一行是该 PO 的汇总行时一并删除，避免待建订单残留孤立汇总行
            if (i == runs.size() - 1 && isSummaryRow(pendingRows, run.getLast().rowIndex() + 1)) {
                size++;
                summaryDeleted = true;
            }
            ranges.add(new int[]{run.getFirst().rowIndex() + 1, size});
        }
        weComSheetManager.deleteRows(pendingSheet.docId(), pendingSheet.sheetId(), ranges, WeComSheetConstants.DIMENSION_ROWS);
        log.info("【{}】PO 已搬移至已建订单, poNo={}, 搬移明细行数={}, 汇总行={}", LOG_BIZ, poNo, poRows.size(),
                summaryDeleted ? "已删除" : "未找到");
    }

    /**
     * 判断「待建订单」指定行号的下一行是否为该 PO 的汇总行
     *
     * @param pendingRows 「待建订单」现有数据行
     * @param rowIndex    待判断行号（0 基，含表头行）
     * @return 该行产品名称与订单状态均为空返回 {@code true}
     */
    private boolean isSummaryRow(List<HeartSheetOrderRow> pendingRows, int rowIndex) {
        for (HeartSheetOrderRow row : pendingRows) {
            if (row.rowIndex() == rowIndex) {
                return isSummaryRow(row);
            }
        }
        return false;
    }

    /**
     * 判断「待建订单」某行是否为汇总行：产品名称与订单状态均为空
     *
     * @param row 待判断行
     * @return 是汇总行返回 {@code true}
     */
    private boolean isSummaryRow(HeartSheetOrderRow row) {
        return !StringUtils.hasText(row.cell(HeartOrderConstants.SHEET_COL_PRODUCT_NAME))
                && !StringUtils.hasText(row.cell(HeartOrderConstants.SHEET_COL_ORDER_STATUS));
    }

    /**
     * 按「已建订单」表头列名把明细行转换为待写入行数据
     *
     * @param createdSheet 「已建订单」子表布局
     * @param rows         明细行
     * @return 行数据，每行长度等于子表列数，缺失列为空串
     */
    private List<List<String>> toCreatedSheetValues(HeartSheetLayout createdSheet, List<HeartSheetOrderRow> rows) {
        List<List<String>> values = new ArrayList<>(rows.size());
        for (HeartSheetOrderRow row : rows) {
            List<String> line = new ArrayList<>(createdSheet.columnCount());
            for (String title : createdSheet.titles()) {
                String value = row.cell(title);
                line.add(value == null ? "" : value);
            }
            values.add(line);
        }
        return values;
    }

    /**
     * 校验「已建订单」目标行区间未被占用，避免覆盖已有数据
     *
     * @param createdRows 「已建订单」现有数据行
     * @param poNo        PO 号
     * @param startRow    写入起始行（0 基，含表头行）
     * @param size        本次写入行数（数据行与汇总行合计）
     * @throws BizException 目标行区间存在内容时抛出，由搬移阶段统一告警
     */
    private void assertRangeWritable(List<HeartSheetOrderRow> createdRows, String poNo, int startRow, int size) {
        int endRow = startRow + size;
        for (HeartSheetOrderRow row : createdRows) {
            if (row.rowIndex() >= startRow && row.rowIndex() < endRow) {
                log.warn("【{}】已建订单目标行区间非空, 停止写入避免覆盖, poNo={}, startRow={}, 行数={}, 冲突行号={}",
                        LOG_BIZ, poNo, startRow, size, row.rowIndex());
                throw new BizException(ResultCode.INTEGRATION_ERROR,
                        "已建订单目标行区间非空, 停止写入避免覆盖, poNo=" + poNo);
            }
        }
    }

    /**
     * 为「已建订单」中已存在的 PO 补写缺失的汇总行
     *
     * <p>该 PO 数据块末行的下一行：PO 列等于该 PO 时视为汇总行已存在；为空时补写汇总；
     * 已有其他内容或超出子表行数时跳过并记 WARN / INFO，不覆盖任何数据。</p>
     *
     * @param createdSheet 「已建订单」子表布局
     * @param createdRows  「已建订单」现有数据行
     * @param poNo         PO 号
     */
    private void appendMissingSummaryRow(HeartSheetLayout createdSheet, List<HeartSheetOrderRow> createdRows,
                                         String poNo) {
        List<HeartSheetOrderRow> existingRows = new ArrayList<>();
        for (HeartSheetOrderRow row : createdRows) {
            if (poNo.equals(row.cell(HeartOrderConstants.SHEET_COL_PO))) {
                existingRows.add(row);
            }
        }
        if (existingRows.isEmpty()) {
            log.info("【{}】已建订单未找到该 PO 数据行, 跳过补写汇总行, poNo={}", LOG_BIZ, poNo);
            return;
        }
        int summaryRowIndex = existingRows.getLast().rowIndex() + 1;
        HeartSheetOrderRow occupiedRow = null;
        for (HeartSheetOrderRow row : createdRows) {
            if (row.rowIndex() == summaryRowIndex) {
                occupiedRow = row;
                break;
            }
        }
        if (occupiedRow != null && poNo.equals(occupiedRow.cell(HeartOrderConstants.SHEET_COL_PO))) {
            log.info("【{}】已建订单该 PO 汇总行已存在, 跳过补写, poNo={}, 汇总行号={}", LOG_BIZ, poNo, summaryRowIndex);
            return;
        }
        if (occupiedRow != null) {
            log.warn("【{}】已建订单汇总行目标位置已有其他数据, 跳过补写, poNo={}, 目标行号={}",
                    LOG_BIZ, poNo, summaryRowIndex);
            return;
        }
        if (summaryRowIndex >= createdSheet.rowCount()) {
            log.info("【{}】已建订单汇总行目标位置超出子表行数, 跳过补写, poNo={}, 目标行号={}, 子表行数={}",
                    LOG_BIZ, poNo, summaryRowIndex, createdSheet.rowCount());
            return;
        }
        List<String> summaryRow = buildSummaryRow(createdSheet, poNo, toCreatedSheetValues(createdSheet, existingRows));
        log.info("【{}】写入已建订单汇总行, poNo={}, startRow={}, 非空列数={}", LOG_BIZ, poNo, summaryRowIndex,
                summaryRow.stream().filter(StringUtils::hasText).count());
        writeRows(createdSheet, summaryRowIndex, 0, List.of(summaryRow), buildSummaryCellFormat());
    }

    /**
     * 构建 PO 汇总行：PO 列填 PO 号，仅对 {@link HeartOrderConstants#SHEET_SUMMARY_COL_TITLES} 中且表头存在的列求和，其余列留空
     *
     * @param createdSheet 「已建订单」子表布局
     * @param poNo         PO 号
     * @param values       该 PO 已写入「已建订单」的行数据，列顺序与表头一致
     * @return 汇总行，长度等于子表列数
     */
    private List<String> buildSummaryRow(HeartSheetLayout createdSheet, String poNo, List<List<String>> values) {
        List<String> summary = new ArrayList<>(Collections.nCopies(createdSheet.columnCount(), ""));
        int poIndex = createdSheet.columnIndex(HeartOrderConstants.SHEET_COL_PO);
        if (poIndex >= 0) {
            summary.set(poIndex, poNo);
        }
        for (String title : HeartOrderConstants.SHEET_SUMMARY_COL_TITLES) {
            int columnIndex = createdSheet.columnIndex(title);
            if (columnIndex < 0) {
                log.warn("【{}】已建订单表头缺少汇总列, 跳过该列求和, 列名={}", LOG_BIZ, title);
                continue;
            }
            BigDecimal total = BigDecimal.ZERO;
            for (List<String> line : values) {
                total = total.add(parseSummaryAmount(poNo, title, line.get(columnIndex)));
            }
            // 包干费逐行分摊后合计存在 0.01 级偏差，汇总行按整数四舍五入展示
            if (HeartOrderConstants.SHEET_SUMMARY_INTEGER_COL_TITLES.contains(title)) {
                summary.set(columnIndex, total.setScale(0, RoundingMode.HALF_UP).toPlainString());
            } else {
                summary.set(columnIndex, total.stripTrailingZeros().toPlainString());
            }
        }
        return summary;
    }

    /**
     * 解析汇总列数值：去除千分位逗号与空白后转为数值，空值或非数字按 0 计并记 WARN
     *
     * @param poNo  PO 号
     * @param title 列名
     * @param value 单元格原值
     * @return 可参与求和的数值，异常时为 0
     */
    private BigDecimal parseSummaryAmount(String poNo, String title, String value) {
        if (!StringUtils.hasText(value)) {
            return BigDecimal.ZERO;
        }
        String normalized = value.replace(",", "").trim();
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            log.warn("【{}】汇总列数值非法, 按 0 计, poNo={}, 列名={}, 原值={}", LOG_BIZ, poNo, title, value);
            return BigDecimal.ZERO;
        }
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
     * 按子表标题一次性读取在线表格子表：整表读取后本地解析表头、最后非空行与数据行
     *
     * @param title 子表标题
     * @return 子表布局与数据行
     * @throws BizException 文档未配置、子表不存在或读取失败时抛出
     */
    private SheetView readSheet(String title) {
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
            WeComSheetData data = weComSheetManager.readWholeSheet(
                    docId, targetSheet.getSheetId(), rowCount, columnCount);
            HeartSheetLayout layout = new HeartSheetLayout(docId, targetSheet.getSheetId(), rowCount, columnCount,
                    data.titles(), data.lastNonEmptyRow());
            log.info("【{}】订单表格子表读取完成, title={}, sheetId={}, 行数={}, 列数={}, 最后非空行={}",
                    LOG_BIZ, title, targetSheet.getSheetId(), rowCount, columnCount, layout.lastNonEmptyRow());
            return new SheetView(layout, toSheetRows(layout, data.rows()));
        } catch (BizException e) {
            log.error("【{}】订单表格子表读取失败, title={}, error={}", LOG_BIZ, title, e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("【{}】订单表格子表读取异常, title={}", LOG_BIZ, title, e);
            throw new BizException(ResultCode.INTEGRATION_ERROR, "读取在线表格子表异常: " + title + ", " + e.getMessage(), e);
        }
    }

    /**
     * 将整表读取的数据行映射为按表头命名的数据行，全空行跳过
     *
     * @param sheet    子表布局
     * @param dataRows 整表读取的数据行（不含表头）
     * @return 数据行，行号为 0 基（含表头行）
     */
    private static List<HeartSheetOrderRow> toSheetRows(HeartSheetLayout sheet, List<List<String>> dataRows) {
        List<HeartSheetOrderRow> rows = new ArrayList<>();
        for (int i = 0; i < dataRows.size(); i++) {
            List<String> values = dataRows.get(i);
            Map<String, String> cellsByTitle = new LinkedHashMap<>();
            boolean nonEmpty = false;
            for (int c = 0; c < values.size() && c < sheet.titles().size(); c++) {
                String text = values.get(c);
                if (StringUtils.hasText(text)) {
                    nonEmpty = true;
                }
                cellsByTitle.put(sheet.titles().get(c), text);
            }
            if (nonEmpty) {
                // 数据行下标 i 对应表格第 2 行起，行号统一为 0 基（含表头行）
                rows.add(new HeartSheetOrderRow(i + 1, cellsByTitle));
            }
        }
        return rows;
    }

    /**
     * 子表读取结果
     *
     * @param layout 子表布局
     * @param rows   数据行，行号为 0 基（含表头行）
     */
    private record SheetView(HeartSheetLayout layout, List<HeartSheetOrderRow> rows) {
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
            // 汇总行只有 PO 列与汇总列有值，产品名称与订单状态均为空，不参与明细分组
            if (isSummaryRow(row)) {
                log.info("【{}】跳过待建订单汇总行, 行号={}, poNo={}", LOG_BIZ, row.rowIndex() + 1, poNo);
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
