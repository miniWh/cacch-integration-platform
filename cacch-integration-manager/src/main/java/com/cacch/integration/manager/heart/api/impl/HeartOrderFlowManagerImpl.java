package com.cacch.integration.manager.heart.api.impl;

import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartOrderConstants;
import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.constant.heart.HeartPoRuleConstants;
import com.cacch.integration.common.constant.heart.HeartPortConstants;
import com.cacch.integration.common.constant.wecom.WeComSheetConstants;
import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import com.cacch.integration.common.dto.heart.HeartSheetLayout;
import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.common.dto.wecom.WeComSheetData;
import com.cacch.integration.common.enums.heart.HeartProductFixedDataEnum;
import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartMailDO;
import com.cacch.integration.integration.heart.client.dto.HeartPoInfo;
import com.cacch.integration.integration.heart.client.dto.HeartPoItemInfo;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetCellFormat;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetProperty;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import com.cacch.integration.manager.heart.api.IHeartOrderCommitManager;
import com.cacch.integration.manager.heart.api.IHeartOrderFlowManager;
import com.cacch.integration.manager.wecom.api.IWeComSheetManager;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import com.cacch.integration.manager.heart.flow.HeartFlowContext;
import com.cacch.integration.manager.heart.flow.HeartFlowExecutor;
import com.cacch.integration.manager.heart.flow.HeartFlowStage;
import com.cacch.integration.service.heart.api.IHeartMailService;
import com.cacch.integration.service.heart.api.IHeartPortService;
import com.cacch.integration.service.heart.api.IHeartPoParseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Heart 客户 PO 订单流程编排实现
 *
 * <p>一次调用按「邮件拉取 → AI 解析 → 取号 → 写入待建订单」处理待解析邮件，
 * 单轮最多处理 {@code HeartPoParseConstants.PARSE_MAX_PER_ROUND} 封，解析结果只写入在线表格、不落库，
 * 单封失败不影响其余邮件。落库与建单由 {@link IHeartOrderCommitManager} 编排。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeartOrderFlowManagerImpl implements IHeartOrderFlowManager {

    /**
     * 轮次标识格式，用于企微告警按轮次去重
     */
    private static final DateTimeFormatter ROUND_ID_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    /**
     * 「创建时间」列写入格式
     */
    private static final DateTimeFormatter CREATED_AT_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 写入「待建订单」时须校验非空的列及其计算依赖列（备注允许为空，不在校验范围）
     *
     * <p>键为列名，值为该列计算所依赖的列；依赖列为 {@link HeartOrderConstants#DATA_SOURCE_ITEM_USD_EXCHANGE_RATE} 时，
     * 表示该列依赖「数据源」子表的 USD汇率。表格中存在而值为空的列记为建单失败原因，依赖列为空时在原因中一并标注。</p>
     */
    private static final Map<String, List<String>> REQUIRED_COLUMN_DEPENDS = buildRequiredColumnDepends();

    /**
     * 阶段：邮件拉取入库
     */
    private static final String STAGE_PULL = "mail-pull";

    private final IHeartMailService heartMailService;

    private final IHeartPoParseService heartPoParseService;

    private final IHeartPortService heartPortService;

    private final HeartFlowExecutor heartFlowExecutor;

    private final HeartProperties heartProperties;

    private final IWeComSheetManager weComSheetManager;

    private final IWeComWebhookManager weComWebhookManager;

    @Override
    public HeartOrderBatchSubmitResult parseOrder(LocalDateTime startTime, LocalDateTime endTime) {
        HeartSheetLayout sheet = null;
        HeartFlowContext context = null;
        WebhookAlertEnum stage = WebhookAlertEnum.HEART_MAIL_PULL_TASK;
        try {
            context = new HeartFlowContext(newRoundId(), startTime, endTime);
            log.info("【{}】收到 Heart 订单解析请求, roundId={}, startTime={}, endTime={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), startTime, endTime);
            // 1. 先拉取邮件入库，避免无新邮件时调用无关接口
            pullMails(context);
            // 2. 无待解析邮件直接返回
            stage = WebhookAlertEnum.HEART_MAIL_PARSE_TASK;
            List<HeartMailDO> mails = heartPoParseService.listPendingParseMails(HeartPoParseConstants.PARSE_MAX_PER_ROUND);
            if (mails.isEmpty()) {
                log.info("【{}】无待解析邮件, 本轮跳过, roundId={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
                return buildBatchResult(new RoundWriteStats(0, 0, 0));
            }
            // 3. 读取「待建订单」子表
            stage = WebhookAlertEnum.HEART_PO_SHEET_READ_FAILED;
            sheet = readPendingOrderSheet();
            // 4. AI 解析（不落库）→ 按明细展开写入在线表格 → 标记邮件已解析
            stage = WebhookAlertEnum.HEART_PO_FLOW_TASK;
            return buildBatchResult(parseAndWritePendingOrderRecords(sheet, mails, context));
        } catch (Exception e) {
            alertSubmitFailure(stage, sheet, context, e);
            if (e instanceof BizException bizException) {
                throw bizException;
            }
            throw new BizException(ResultCode.INTEGRATION_ERROR, "Heart 订单解析流程异常: " + e.getMessage(), e);
        }
    }

    /**
     * 读取「待建订单」在线表格布局
     *
     * <p>读取顺序：子表属性（按标题精确定位）→ 首行表头列名 → 自底部定位最后非空行；
     * 任一环节失败抛出业务异常，由 {@code parseOrder} 统一告警并阻塞后续流程。</p>
     *
     * @return 待建订单子表布局（docId、sheetId、行列数、表头列名、最后非空行）
     * @throws BizException 在线表格未配置、子表不存在或读取失败
     */
    private HeartSheetLayout readPendingOrderSheet() {
        String docId = heartProperties.getSmartSheet() == null ? null : heartProperties.getSmartSheet().getDocId();
        if (!StringUtils.hasText(docId)) {
            throw sheetReadFailure(null, "未配置 heart.smart-sheet.doc-id", null);
        }
        try {
            WeComSheetPropertiesResponse propertiesResponse = weComSheetManager.getSheetProperties(docId);
            List<WeComSheetProperty> sheetList = propertiesResponse == null || propertiesResponse.getProperties() == null
                    ? List.of() : propertiesResponse.getProperties();
            log.info("【{}】在线表格子表属性读取完成, docId={}, 子表数={}", HeartOrderLogConstants.LOG_BIZ, docId, sheetList.size());
            for (WeComSheetProperty property : sheetList) {
                log.info("【{}】子表属性, sheetId={}, title={}, 行数={}, 列数={}", HeartOrderLogConstants.LOG_BIZ,
                        property.getSheetId(), property.getTitle(), property.getRowCount(), property.getColumnCount());
            }
            WeComSheetProperty targetSheet = sheetList.stream()
                    .filter(sheet -> sheet.getTitle() != null
                            && HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER.equals(sheet.getTitle().trim()))
                    .findFirst()
                    .orElse(null);
            if (targetSheet == null) {
                throw new BizException(ResultCode.INTEGRATION_ERROR,
                        "未找到标题为「" + HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER + "」的子表");
            }
            int rowCount = targetSheet.getRowCount() == null ? 0 : targetSheet.getRowCount();
            int columnCount = targetSheet.getColumnCount() == null ? 0 : targetSheet.getColumnCount();
            if (columnCount < 1) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, String.format("待建订单子表列数为 0, sheetId=%s", targetSheet.getSheetId()));
            }
            log.info("【{}】命中待建订单子表, docId={}, sheetId={}, 行数={}, 列数={}",
                    HeartOrderLogConstants.LOG_BIZ, docId, targetSheet.getSheetId(), rowCount, columnCount);

            WeComSheetData data = weComSheetManager.readWholeSheet(
                    docId, targetSheet.getSheetId(), rowCount, columnCount);
            List<String> titles = data.titles();
            int lastNonEmptyRow = data.lastNonEmptyRow();
            log.info("【{}】待建订单子表表头与数据行定位完成, sheetId={}, 表头={}, 最后非空行={}, 下次写入起始行={}",
                    HeartOrderLogConstants.LOG_BIZ, targetSheet.getSheetId(), titles, lastNonEmptyRow, lastNonEmptyRow + 1);
            return new HeartSheetLayout(docId, targetSheet.getSheetId(), rowCount, columnCount, titles, lastNonEmptyRow);
        } catch (BizException e) {
            throw sheetReadFailure(docId, e.getMessage(), e);
        } catch (Exception e) {
            throw sheetReadFailure(docId, "读取待建订单表格异常: " + e.getMessage(), e);
        }
    }

    @Override
    public HeartSheetLayout viewPendingOrderSheetLayout() {
        return readPendingOrderSheet();
    }

    /**
     * AI 解析待处理邮件并按明细展开写入「待建订单」子表
     *
     * <p>数据来源为已入库邮件，解析结果不落库；仅写入成功的邮件标记为已解析。
     * 每条明细一行、主表字段每行重复；按首行表头列名匹配写入，未匹配列与空值跳过；
     * 从最后非空行的下一行起追加写入，同一轮内先收集全部邮件待写入记录，再按 PO 号升序（排序单位为邮件，封内多个 PO 按 PO 号升序）依次写入；
     * 表格中任一必填列为空的明细行置为「建单失败」并在「失败原因」列写明全部原因，同一 PO 存在失败明细行时该 PO 全部明细行连带置为「建单失败」；
     * 产品名称未命中固定数据的明细行照常写入并计入失败原因，同时发送企微告警；
     * 解析正常的 PO 在写入前从「CAC PO源」子表按行序取一个「未使用」的 CAC PO 号，先把源表状态标记为「已使用」，
     * 再把号码写入该 PO 全部明细行的「CAC PO」列；取号失败的 PO 不取号、照常写入并置为「建单失败」，
     * 在「失败原因」列标注待人工分配并发送企微告警；待建订单写入失败时恢复本次标记的号码；
     * 目的港按勤策港口对象查询结果写入，未命中回退解析的目的港原文或目的地原文，打托方式按本轮写入备注的值判断，创建时间取本轮写入时刻；
     * USD 汇率在每轮开始时从「数据源」子表读取一次，本轮各行共用，汇率不可用时「USD毛利」列留空并告警；
     * 无有效待写入记录按解析失败处理（累计重试次数，超限转人工复核）；
     * 写入失败仅记日志并保持邮件原状态，下轮重试，不阻断同轮其余邮件。</p>
     *
     * @param sheet   待建订单子表布局
     * @param mails   待解析邮件列表
     * @param context 本轮流程上下文
     * @return 本轮写入统计（待处理邮件数、写入成功邮件数、实际写入记录数）
     */
    private RoundWriteStats parseAndWritePendingOrderRecords(HeartSheetLayout sheet, List<HeartMailDO> mails,
                                                             HeartFlowContext context) {
        String createdAt = LocalDateTime.now().format(CREATED_AT_FORMATTER);
        String usdExchangeRate = readUsdExchangeRate(sheet.docId());
        List<MailWritePlan> plans = collectWritePlans(sheet, mails, context, createdAt, usdExchangeRate);
        // 本轮按 PO 号升序写入：排序单位为邮件，封内多个 PO 已按 PO 号升序聚在同一记录块内
        plans.sort(Comparator.comparing(MailWritePlan::sortPoNo, Comparator.nullsLast(String::compareTo)));
        log.info("【{}】本轮写入顺序, 待写入邮件 {} 封, PO 号顺序={}", HeartOrderLogConstants.LOG_BIZ, plans.size(),
                plans.stream().map(MailWritePlan::sortPoNo).toList());
        int processedMails = 0;
        int totalRecords = 0;
        int written = 0;
        int nextRow = sheet.lastNonEmptyRow() + 1;
        for (MailWritePlan plan : plans) {
            HeartMailDO mail = plan.mail();
            // 先把源表号码标记为「已使用」再写待建订单，写入失败时恢复本次标记的号码
            CacPoAssignment cacPoAssignment = assignCacPoNumbers(sheet, mail, plan.poGroups());
            int writtenCount;
            try {
                writtenCount = writeRecords(sheet, nextRow, plan.records());
            } catch (Exception e) {
                log.error("【{}】待建订单写入失败, 跳过该邮件, mailId={}, 起始行={}, 待写入 {} 行",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), nextRow, plan.records().size(), e);
                List<Integer> unrestoredRows = restoreCacPoNumbers(sheet.docId(), cacPoAssignment.source(), cacPoAssignment.markedRows());
                if (!unrestoredRows.isEmpty()) {
                    alertCacPoAssignFailed(sheet.docId(), "mailId=" + mail.getId(),
                            "待建订单写入失败, 已标记的 CAC PO 号恢复为「未使用」失败, 请人工核对, 源表行=" + unrestoredRows);
                }
                continue;
            }
            heartPoParseService.markMailParsed(mail.getId());
            processedMails++;
            nextRow += writtenCount;
            totalRecords += plan.records().size();
            written += writtenCount;
            log.info("【{}】单封邮件写入完成, mailId={}, PO {} 条, 写入 {} 行, sheetId={}, 起始行={}",
                    HeartOrderLogConstants.LOG_BIZ, mail.getId(), plan.poInfos().size(),
                    writtenCount, sheet.sheetId(), nextRow - writtenCount);
        }
        log.info("【{}】待建订单写入完成, 待处理邮件 {} 封, 成功 {} 封, 待写入记录 {} 条, 实际写入 {} 条, sheetId={}",
                HeartOrderLogConstants.LOG_BIZ, mails.size(), processedMails,
                totalRecords, written, sheet.sheetId());
        return new RoundWriteStats(mails.size(), processedMails, written);
    }

    /**
     * 收集本轮全部邮件的待写入记录（解析、组装与校验，不写表、不取 CAC PO 号）
     *
     * <p>解析结果不落库；邮件内多个 PO 先按 PO 号升序排列，再按明细行、汇总行顺序拼接；
     * 解析结果为空或无有效待写入记录的邮件按解析失败处理，不参与后续写入排序。</p>
     *
     * @param sheet           待建订单子表布局
     * @param mails           待解析邮件列表
     * @param context         本轮流程上下文
     * @param createdAt       本轮写入时刻（yyyy-MM-dd HH:mm:ss），写入「创建时间」列
     * @param usdExchangeRate 本轮读取的 USD 汇率，不可用时为 {@code null}
     * @return 待写入邮件计划（保持原邮件相对顺序，由调用方按 PO 号排序）
     */
    private List<MailWritePlan> collectWritePlans(HeartSheetLayout sheet, List<HeartMailDO> mails,
                                                  HeartFlowContext context, String createdAt, String usdExchangeRate) {
        List<MailWritePlan> plans = new ArrayList<>(mails.size());
        for (HeartMailDO mail : mails) {
            List<HeartPoInfo> poInfos = heartPoParseService.parseMailForSheet(mail, context.getRoundId());
            if (poInfos.isEmpty()) {
                continue;
            }
            List<PoWriteRecords> poGroups = buildWriteRecords(sheet, mail, poInfos, createdAt, usdExchangeRate);
            poGroups.sort(Comparator.comparing(group -> sortKey(group.poNo()), Comparator.nullsLast(String::compareTo)));
            List<WriteLine> records = new ArrayList<>();
            for (PoWriteRecords group : poGroups) {
                List<Map<String, String>> groupRecords = new ArrayList<>(group.records().size());
                for (WriteRecord record : group.records()) {
                    groupRecords.add(record.values());
                    records.add(new WriteLine(record.values(), false));
                }
                // 每个 PO 明细末尾追加汇总行，汇总取自本 PO 即将写入的明细值
                if (!groupRecords.isEmpty()) {
                    Map<String, String> summary = buildSummaryRecord(sheet, group.poNo(), groupRecords);
                    records.add(new WriteLine(summary, true));
                    log.info("【{}】写入待建订单汇总行, poNo={}, 非空列数={}", HeartOrderLogConstants.LOG_BIZ,
                            group.poNo(), summary.values().stream().filter(StringUtils::hasText).count());
                }
            }
            if (records.isEmpty()) {
                int itemCount = poInfos.stream().mapToInt(po -> po.getItems() == null ? 0 : po.getItems().size()).sum();
                log.info("【{}】邮件无有效待写入记录, 标记解析失败, mailId={}, PO {} 条, 明细 {} 条",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), poInfos.size(), itemCount);
                heartPoParseService.markMailParseFailed(mail, context.getRoundId(),
                        "解析结果无有效待写入记录, PO " + poInfos.size() + " 条, 明细 " + itemCount + " 条");
                continue;
            }
            String sortPoNo = poGroups.stream().map(PoWriteRecords::poNo).map(HeartOrderFlowManagerImpl::sortKey)
                    .filter(StringUtils::hasText).findFirst().orElse(null);
            plans.add(new MailWritePlan(mail, poInfos, poGroups, records, sortPoNo));
        }
        return plans;
    }

    /**
     * 生成 PO 号排序键：去除首尾空白，空值返回 {@code null} 并排在最后
     *
     * @param poNo PO 号
     * @return 排序键
     */
    private static String sortKey(String poNo) {
        return StringUtils.hasText(poNo) ? poNo.trim() : null;
    }

    /**
     * 构建单个 PO 的汇总行：PO 列填 PO 号，汇总列按明细值求和，其余列留空（不写 CAC PO、订单状态、产品名称）
     *
     * <p>汇总口径与「已建订单」一致：{@link HeartOrderConstants#SHEET_SUMMARY_COL_TITLES} 中的列求和，
     * 其中 {@link HeartOrderConstants#SHEET_SUMMARY_INTEGER_COL_TITLES} 中的列四舍五入取整，其余列去掉末尾零。</p>
     *
     * @param sheet 待建订单子表布局
     * @param poNo  PO 号
     * @param rows  本 PO 即将写入的明细记录
     * @return 汇总行（表头列名 → 文本值）
     */
    private Map<String, String> buildSummaryRecord(HeartSheetLayout sheet, String poNo, List<Map<String, String>> rows) {
        Map<String, String> summary = new LinkedHashMap<>();
        if (sheet.columnIndex(HeartOrderConstants.SHEET_COL_PO) >= 0) {
            summary.put(HeartOrderConstants.SHEET_COL_PO, poNo);
        }
        for (String title : HeartOrderConstants.SHEET_SUMMARY_COL_TITLES) {
            if (sheet.columnIndex(title) < 0) {
                log.warn("【{}】待建订单表头缺少汇总列, 跳过该列求和, 列名={}", HeartOrderLogConstants.LOG_BIZ, title);
                continue;
            }
            BigDecimal total = BigDecimal.ZERO;
            for (Map<String, String> row : rows) {
                total = total.add(parseSummaryAmount(poNo, title, row.get(title)));
            }
            summary.put(title, HeartOrderConstants.SHEET_SUMMARY_INTEGER_COL_TITLES.contains(title)
                    ? total.setScale(0, RoundingMode.HALF_UP).toPlainString()
                    : total.stripTrailingZeros().toPlainString());
        }
        return summary;
    }

    /**
     * 解析汇总列的单行数值：去掉千分位后转数值，空值按 0 计，非法数值记 WARN 后按 0 计
     *
     * @param poNo  PO 号
     * @param title 列名
     * @param value 单元格文本
     * @return 数值
     */
    private BigDecimal parseSummaryAmount(String poNo, String title, String value) {
        if (!StringUtils.hasText(value)) {
            return BigDecimal.ZERO;
        }
        String normalized = value.replace(",", "").trim();
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            log.warn("【{}】待建订单汇总列数值非法, 按 0 计, poNo={}, 列名={}, 原值={}",
                    HeartOrderLogConstants.LOG_BIZ, poNo, title, value);
            return BigDecimal.ZERO;
        }
    }

    /**
     * 将待写入行按在线表格单次写入上限分批追加到指定起始行
     *
     * <p>行宽取记录中命中表头的最大列编号 + 1，未赋值单元格写空字符串；
     * 明细行与汇总行在同一次请求内写入并逐行携带样式：明细行不传样式（由企微表格 Manager 套用默认文字样式，
     * 宋体、10 号字），汇总行加粗。在线表格行按需扩展，接口返回的行数不代表可写入上限，写入失败由在线表格接口报错。</p>
     *
     * @param sheet    待建订单子表布局
     * @param startRow 写入起始行编号（从 0 开始）
     * @param lines    待写入行（含明细行与汇总行）
     * @return 实际写入行数
     * @throws BizException 写入失败
     */
    private int writeRecords(HeartSheetLayout sheet, int startRow, List<WriteLine> lines) {
        int width = 0;
        for (WriteLine line : lines) {
            for (String title : line.values().keySet()) {
                width = Math.max(width, sheet.columnIndex(title) + 1);
            }
        }
        int rowsPerBatch = Math.max(1, Math.min(WeComSheetConstants.UPDATE_MAX_ROWS, WeComSheetConstants.UPDATE_MAX_CELLS / Math.max(1, width)));
        WeComSheetCellFormat summaryCellFormat = buildSummaryCellFormat();
        int offset = 0;
        while (offset < lines.size()) {
            List<WriteLine> batch = lines.subList(offset, Math.min(offset + rowsPerBatch, lines.size()));
            List<List<String>> rows = new ArrayList<>(batch.size());
            List<WeComSheetCellFormat> rowCellFormats = new ArrayList<>(batch.size());
            for (WriteLine line : batch) {
                String[] row = new String[width];
                Arrays.fill(row, "");
                for (Map.Entry<String, String> entry : line.values().entrySet()) {
                    row[sheet.columnIndex(entry.getKey())] = entry.getValue();
                }
                rows.add(List.of(row));
                rowCellFormats.add(line.summary() ? summaryCellFormat : null);
            }
            weComSheetManager.updateRangeWithRowFormats(sheet.docId(), sheet.sheetId(), startRow + offset, 0, rows, rowCellFormats);
            offset += batch.size();
        }
        return lines.size();
    }

    /**
     * 构建汇总行单元格样式：默认文字样式（宋体、10 号字）基础上加粗，与「已建订单」汇总行口径一致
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
     * 将 AI 解析结果按明细展开为待写入记录
     *
     * <p>每个 PO 组装前查询一次勤策目的港名称；表格中任一必填列为空的明细行记为建单失败，
     * 同一 PO 任一明细行建单失败时，该 PO 全部明细行连带置为「建单失败」并写明失败原因；
     * 产品名称未命中固定数据时照常组装写入并计入失败原因，同时发送企微告警。</p>
     *
     * @param sheet           待建订单子表布局
     * @param mail            PO 所属邮件，用于日志与告警定位
     * @param poInfos         AI 解析结果
     * @param createdAt       本轮写入时刻（yyyy-MM-dd HH:mm:ss），写入「创建时间」列
     * @param usdExchangeRate 本轮读取的 USD 汇率，不可用时为 {@code null}，此时「USD毛利」列留空
     * @return 按 PO 分组的待写入记录（含建单失败原因）
     */
    private List<PoWriteRecords> buildWriteRecords(HeartSheetLayout sheet, HeartMailDO mail,
                                                   List<HeartPoInfo> poInfos, String createdAt,
                                                   String usdExchangeRate) {
        List<PoWriteRecords> poGroups = new ArrayList<>();
        int recordNo = 0;
        int skipped = 0;
        for (HeartPoInfo po : poInfos) {
            List<HeartPoItemInfo> items = po.getItems() == null ? List.of() : po.getItems();
            if (items.isEmpty()) {
                log.info("【{}】PO 无明细行, 跳过写入, poNo={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo());
                continue;
            }
            List<String> unmatchedProductNames = items.stream()
                    .map(HeartPoItemInfo::getProductName)
                    .filter(productName -> HeartProductFixedDataEnum.match(productName) == null)
                    .distinct()
                    .toList();
            if (!unmatchedProductNames.isEmpty()) {
                log.info("【{}】PO 明细品名未命中固定数据, 相关明细行标记建单失败, mailId={}, poNo={}, 明细 {} 条, 未命中品名={}, 归一化={}",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), po.getPoNo(), items.size(), unmatchedProductNames,
                        unmatchedProductNames.stream().map(HeartProductFixedDataEnum::normalize).toList());
                alertProductUnmatched(mail, po, unmatchedProductNames);
            }
            String dischargePortName = resolveDischargePortName(po);
            List<WriteRecord> poRecords = new ArrayList<>();
            int failedRows = 0;
            for (HeartPoItemInfo item : items) {
                recordNo++;
                WriteRecord record = buildWriteItem(sheet, po, item, recordNo, dischargePortName, createdAt,
                        usdExchangeRate);
                if (record == null) {
                    skipped++;
                    continue;
                }
                if (!record.failReasons().isEmpty()) {
                    failedRows++;
                }
                poRecords.add(record);
            }
            if (failedRows > 0) {
                log.info("【{}】PO 存在建单失败明细行, 全部明细行连带置为建单失败, mailId={}, poNo={}, 明细 {} 条, 失败明细行 {} 条",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), po.getPoNo(), poRecords.size(), failedRows);
            }
            for (WriteRecord record : poRecords) {
                applyOrderStatus(sheet, record, failedRows > 0);
            }
            poGroups.add(new PoWriteRecords(po.getPoNo(), poRecords));
        }
        int recordCount = poGroups.stream().mapToInt(group -> group.records().size()).sum();
        log.info("【{}】待写入记录组装完成, PO {} 条, 明细 {} 条, 有效记录 {} 条, 跳过 {} 条",
                HeartOrderLogConstants.LOG_BIZ, poInfos.size(), recordNo, recordCount, skipped);
        return poGroups;
    }

    /**
     * 组装单条待写入记录（表头列名 → 文本值），在线表格所有列均按文本写入
     *
     * <p>表格中存在而值为空的必填列记入建单失败原因。</p>
     *
     * @param sheet             待建订单子表布局
     * @param po                PO 解析结果
     * @param item              明细行
     * @param recordNo          记录序号
     * @param dischargePortName 勤策港口对象查询命中的目的港名称，未命中为 {@code null}
     * @param createdAt         本轮写入时刻（yyyy-MM-dd HH:mm:ss）
     * @param usdExchangeRate   本轮读取的 USD 汇率，不可用时为 {@code null}，此时「USD毛利」列留空
     * @return 待写入记录及其建单失败原因；无任何可写列时返回 {@code null}
     */
    private WriteRecord buildWriteItem(HeartSheetLayout sheet, HeartPoInfo po, HeartPoItemInfo item,
                                       int recordNo, String dischargePortName, String createdAt,
                                       String usdExchangeRate) {
        Map<String, String> titleValues = buildRecordValues(po, item, dischargePortName, createdAt, usdExchangeRate);
        Map<String, String> values = new LinkedHashMap<>();
        int skipped = 0;
        for (Map.Entry<String, String> entry : titleValues.entrySet()) {
            if (sheet.columnIndex(entry.getKey()) < 0) {
                log.info("【{}】未找到表头列, 已跳过, title={}, poNo={}, lineNo={}",
                        HeartOrderLogConstants.LOG_BIZ, entry.getKey(), po.getPoNo(), item.getLineNo());
                skipped++;
                continue;
            }
            values.put(entry.getKey(), entry.getValue());
            log.info("【{}】待写入字段, title={}, value={}",
                    HeartOrderLogConstants.LOG_BIZ, entry.getKey(), entry.getValue());
        }
        if (values.isEmpty()) {
            log.info("【{}】记录无可写字段, 跳过该记录, 序号={}, poNo={}, lineNo={}",
                    HeartOrderLogConstants.LOG_BIZ, recordNo, po.getPoNo(), item.getLineNo());
            return null;
        }
        log.info("【{}】待写入记录, 序号={}, poNo={}, lineNo={}, 字段数={}, 未匹配列数={}",
                HeartOrderLogConstants.LOG_BIZ, recordNo, po.getPoNo(), item.getLineNo(), values.size(), skipped);
        return new WriteRecord(values, collectFailReasons(sheet, item, values, usdExchangeRate));
    }

    /**
     * 收集单条记录的建单失败原因（列名 → 原因）
     *
     * <p>表格中存在而值为空的必填列逐列记录原因；计算列为空且其依赖列为空（含 USD汇率不可用）时，在原因中标注依赖列；
     * 产品名称有值但未命中固定数据时记录未命中原因。</p>
     *
     * @param sheet           待建订单子表布局，用于判断列是否存在
     * @param item            明细行
     * @param values          本条记录已写入的字段值（表头列名 → 文本值）
     * @param usdExchangeRate 本轮读取的 USD 汇率，不可用时为 {@code null}
     * @return 失败原因（列名 → 原因），无失败时为空
     */
    private Map<String, String> collectFailReasons(HeartSheetLayout sheet, HeartPoItemInfo item,
                                                   Map<String, String> values, String usdExchangeRate) {
        // 依赖列取值：记录字段值 + 本轮 USD汇率（非表格列，仅用于依赖判断）
        Map<String, String> dependencyValues = new HashMap<>(values);
        if (StringUtils.hasText(usdExchangeRate)) {
            dependencyValues.put(HeartOrderConstants.DATA_SOURCE_ITEM_USD_EXCHANGE_RATE, usdExchangeRate);
        }
        Map<String, String> failReasons = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> column : REQUIRED_COLUMN_DEPENDS.entrySet()) {
            String title = column.getKey();
            if (sheet.columnIndex(title) < 0 || values.containsKey(title)) {
                continue;
            }
            StringBuilder reason = new StringBuilder("「").append(title).append("」为空");
            List<String> blankDepends = column.getValue().stream()
                    .filter(depend -> !dependencyValues.containsKey(depend))
                    .toList();
            if (!blankDepends.isEmpty()) {
                reason.append("（依赖的");
                blankDepends.forEach(depend -> reason.append("「").append(depend).append("」"));
                reason.append("为空）");
            }
            failReasons.put(title, reason.toString());
        }
        if (values.containsKey(HeartOrderConstants.SHEET_COL_PRODUCT_NAME)
                && HeartProductFixedDataEnum.match(item.getProductName()) == null) {
            failReasons.put(HeartOrderConstants.SHEET_COL_PRODUCT_NAME, "「" + HeartOrderConstants.SHEET_COL_PRODUCT_NAME
                    + "」未命中固定数据：" + item.getProductName());
        }
        return failReasons;
    }

    /**
     * 按失败原因写入「订单状态」与「失败原因」列
     *
     * <p>无失败原因时保持默认状态「待确认」；否则状态置为「建单失败」，失败原因按表格列顺序排列、
     * 每项以分号加换行结尾；本行自身无失败原因但同一 PO 其他明细行失败时，追加连带说明。
     * 「订单状态」「失败原因」列不在表格中时对应内容不写入，并记 INFO 日志。</p>
     *
     * @param sheet    待建订单子表布局，用于按列顺序排列失败原因
     * @param record   待写入记录
     * @param poFailed 同一 PO 是否存在建单失败的明细行
     */
    private void applyOrderStatus(HeartSheetLayout sheet, WriteRecord record, boolean poFailed) {
        Map<String, String> failReasons = record.failReasons();
        if (failReasons.isEmpty() && !poFailed) {
            return;
        }
        Map<String, String> values = record.values();
        if (values.containsKey(HeartOrderConstants.SHEET_COL_ORDER_STATUS)) {
            values.put(HeartOrderConstants.SHEET_COL_ORDER_STATUS, HeartOrderConstants.ORDER_STATUS_CREATE_FAILED);
        }
        List<Map.Entry<String, String>> orderedReasons = new ArrayList<>(failReasons.entrySet());
        orderedReasons.sort(Comparator.comparingInt(entry -> sheet.columnIndex(entry.getKey())));
        StringBuilder failReasonText = new StringBuilder();
        for (Map.Entry<String, String> entry : orderedReasons) {
            failReasonText.append(entry.getValue()).append(HeartOrderConstants.FAIL_REASON_LINE_SUFFIX);
        }
        if (failReasons.isEmpty()) {
            failReasonText.append("同一 PO 其他明细行解析失败，本行连带置为建单失败")
                    .append(HeartOrderConstants.FAIL_REASON_LINE_SUFFIX);
        }
        if (sheet.columnIndex(HeartOrderConstants.SHEET_COL_FAIL_REASON) >= 0) {
            values.put(HeartOrderConstants.SHEET_COL_FAIL_REASON, failReasonText.toString());
        } else {
            log.info("【{}】未找到表头列, 失败原因未写入, title={}, poFailed={}",
                    HeartOrderLogConstants.LOG_BIZ, HeartOrderConstants.SHEET_COL_FAIL_REASON, failReasonText);
        }
    }

    /**
     * 为解析正常的 PO 分配 CAC PO 号
     *
     * <p>仅无建单失败原因的 PO 参与取号：每封邮件从「CAC PO源」子表按行序取「未使用」的号码，
     * 先将源表该行「状态」改为「已使用」，再把号码写入该 PO 全部明细行的「CAC PO」列。
     * 取号失败的 PO 不取号、照常写入并置为「建单失败」，在「失败原因」列标注待人工分配并发送企微告警；
     * 待建订单无「CAC PO」列或源表读取失败时不标记源表；源表状态回写失败时恢复本次已标记的号码，
     * 本封邮件参与取号的 PO 一并置为建单失败；源表无可用号码时其余 PO 按无可用号码处理。</p>
     *
     * @param sheet    待建订单子表布局
     * @param mail     PO 所属邮件，用于日志与告警定位
     * @param poGroups 按 PO 分组的待写入记录
     * @return 「CAC PO源」子表信息及本次已标记为「已使用」的行，用于待建订单写入失败时恢复
     */
    private CacPoAssignment assignCacPoNumbers(HeartSheetLayout sheet, HeartMailDO mail,
                                               List<PoWriteRecords> poGroups) {
        List<PoWriteRecords> normalGroups = poGroups.stream()
                .filter(group -> !group.records().isEmpty() && !group.failed())
                .toList();
        if (normalGroups.isEmpty()) {
            return new CacPoAssignment(null, List.of());
        }
        String docId = sheet.docId();
        String mailContext = "mailId=" + mail.getId() + ", poNos=" + normalGroups.stream().map(PoWriteRecords::poNo).toList();
        if (sheet.columnIndex(HeartOrderConstants.SHEET_COL_CAC_PO) < 0) {
            String reason = "「" + HeartOrderConstants.SHEET_COL_CAC_PO + "」列未识别，待人工分配";
            log.info("【{}】待建订单未找到「{}」列, 不取号, 相关 PO 标记建单失败, mailContext={}",
                    HeartOrderLogConstants.LOG_BIZ, HeartOrderConstants.SHEET_COL_CAC_PO, mailContext);
            markCacPoAssignFailed(sheet, normalGroups, reason);
            alertCacPoAssignFailed(docId, mailContext, "待建订单未找到「" + HeartOrderConstants.SHEET_COL_CAC_PO
                    + "」列, 未取号, 相关 PO 已写入待建订单并标记建单失败, 请人工分配 CAC PO 号");
            return new CacPoAssignment(null, List.of());
        }
        CacPoSourceSheet source;
        try {
            source = readCacPoSource(docId);
        } catch (Exception e) {
            String errorReason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            String reason = "「" + HeartOrderConstants.SHEET_COL_CAC_PO + "」源表读取失败，待人工分配";
            log.info("【{}】CAC PO 源表读取终止, 相关 PO 不取号并标记建单失败, mailContext={}, reason={}",
                    HeartOrderLogConstants.LOG_BIZ, mailContext, errorReason);
            log.error("【{}】CAC PO 源表读取失败, docId={}, mailContext={}",
                    HeartOrderLogConstants.LOG_BIZ, docId, mailContext, e);
            markCacPoAssignFailed(sheet, normalGroups, reason);
            alertCacPoAssignFailed(docId, mailContext, "「" + HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE
                    + "」子表读取失败, 相关 PO 已写入待建订单并标记建单失败, 请人工分配 CAC PO 号, reason=" + errorReason);
            return new CacPoAssignment(null, List.of());
        }
        String noNumberReason = "「" + HeartOrderConstants.SHEET_COL_CAC_PO + "」源表无可用号码，待人工分配";
        String writeBackReason = "「" + HeartOrderConstants.SHEET_COL_CAC_PO + "」源表状态回写失败，待人工分配";
        List<Integer> markedRows = new ArrayList<>();
        boolean shortOfNumber = false;
        for (int i = 0; i < normalGroups.size(); i++) {
            PoWriteRecords group = normalGroups.get(i);
            if (markedRows.size() >= source.unusedRows().size()) {
                log.info("【{}】CAC PO 源表无可用号码, PO 不取号并标记建单失败, mailContext={}", HeartOrderLogConstants.LOG_BIZ, mailContext);
                markCacPoAssignFailed(sheet, List.of(group), noNumberReason);
                shortOfNumber = true;
                continue;
            }
            CacPoSourceRow row = source.unusedRows().get(markedRows.size());
            try {
                weComSheetManager.updateRange(docId, source.sheetId(), row.rowIndex(), source.statusColumn(),
                        List.of(List.of(HeartOrderConstants.CAC_PO_SOURCE_STATUS_USED)), null);
            } catch (Exception e) {
                log.info("【{}】CAC PO 源表状态回写终止, 本封邮件参与取号的 PO 均不取号并标记建单失败, mailContext={}, poNo={}, rowIndex={}",
                        HeartOrderLogConstants.LOG_BIZ, mailContext, group.poNo(), row.rowIndex());
                log.error("【{}】CAC PO 源表状态回写失败, docId={}, sheetId={}, rowIndex={}, mailContext={}",
                        HeartOrderLogConstants.LOG_BIZ, docId, source.sheetId(), row.rowIndex(), mailContext, e);
                List<Integer> unrestoredRows = restoreCacPoNumbers(docId, source, markedRows);
                for (PoWriteRecords pending : normalGroups) {
                    for (WriteRecord record : pending.records()) {
                        record.values().remove(HeartOrderConstants.SHEET_COL_CAC_PO);
                    }
                }
                markCacPoAssignFailed(sheet, normalGroups, writeBackReason);
                alertCacPoAssignFailed(docId, mailContext, "「" + HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE
                        + "」子表状态回写失败, 本封邮件参与取号的 PO 均未取号并已标记建单失败, 请人工分配 CAC PO 号, reason="
                        + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
                        + (unrestoredRows.isEmpty() ? "" : ", 恢复为「未使用」失败的源表行=" + unrestoredRows));
                return new CacPoAssignment(null, List.of());
            }
            markedRows.add(row.rowIndex());
            for (WriteRecord record : group.records()) {
                record.values().put(HeartOrderConstants.SHEET_COL_CAC_PO, row.cacPo());
            }
            log.info("【{}】CAC PO 号分配完成, mailId={}, poNo={}, cacPo={}, 源表行={}, 写入明细 {} 行",
                    HeartOrderLogConstants.LOG_BIZ, mail.getId(), group.poNo(), row.cacPo(), row.rowIndex(),
                    group.records().size());
        }
        if (shortOfNumber) {
            alertCacPoAssignFailed(docId, mailContext, "「" + HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE
                    + "」子表无可用号码, 部分 PO 未取号并已写入待建订单且标记建单失败, 请补充号码后人工分配 CAC PO 号");
        }
        return new CacPoAssignment(source, List.copyOf(markedRows));
    }

    /**
     * 将取号失败 PO 的全部明细行置为「建单失败」并追加 CAC PO 分配失败原因
     *
     * @param sheet  待建订单子表布局，用于按列顺序排列失败原因
     * @param groups 取号失败的 PO
     * @param reason 写入「失败原因」列的 CAC PO 分配失败原因
     */
    private void markCacPoAssignFailed(HeartSheetLayout sheet, List<PoWriteRecords> groups, String reason) {
        for (PoWriteRecords group : groups) {
            for (WriteRecord record : group.records()) {
                record.failReasons().put(HeartOrderConstants.SHEET_COL_CAC_PO, reason);
                applyOrderStatus(sheet, record, true);
            }
        }
    }

    /**
     * 读取「CAC PO源」子表中状态为「未使用」的号码
     *
     * <p>按子表标题定位「CAC PO源」子表并读取其前两列，首行按表头名定位「CAC PO」与「状态」列，
     * 自第 2 行起按行序收集「状态」为「未使用」且号码非空的行；读取行数与「数据源」子表一致，
     * 不少于 {@link HeartOrderConstants#DATA_SOURCE_MIN_READ_ROWS} 行（含表头行）。</p>
     *
     * @param docId 在线表格 docId
     * @return 「CAC PO源」子表信息及状态为「未使用」的号码行（按行序）
     * @throws IllegalStateException 子表不存在、首行为空或首行未识别「CAC PO」「状态」表头
     */
    private CacPoSourceSheet readCacPoSource(String docId) {
        WeComSheetPropertiesResponse propertiesResponse = weComSheetManager.getSheetProperties(docId);
        List<WeComSheetProperty> sheetList = propertiesResponse == null || propertiesResponse.getProperties() == null
                ? List.of() : propertiesResponse.getProperties();
        WeComSheetProperty sourceSheet = sheetList.stream()
                .filter(sheet -> sheet.getTitle() != null
                        && HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE.equals(sheet.getTitle().trim()))
                .findFirst()
                .orElse(null);
        if (sourceSheet == null) {
            throw new IllegalStateException(
                    "未找到标题为「" + HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE + "」的子表");
        }
        int rowCount = sourceSheet.getRowCount() == null ? 0 : sourceSheet.getRowCount();
        int readRows = Math.max(rowCount, HeartOrderConstants.DATA_SOURCE_MIN_READ_ROWS);
        WeComSheetRangeDataResponse response = weComSheetManager.getSheetRangeData(docId,
                sourceSheet.getSheetId(), "A1:B" + readRows);
        List<WeComSheetRangeDataResponse.WeComRowData> rows = response == null || response.getGridData() == null
                || response.getGridData().getRows() == null ? List.of() : response.getGridData().getRows();
        if (rows.isEmpty() || rows.getFirst() == null || rows.getFirst().getValues() == null) {
            throw new IllegalStateException("「" + HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE
                    + "」子表首行为空, sheetId=" + sourceSheet.getSheetId());
        }
        List<WeComSheetRangeDataResponse.WeComCellData> headerCells = rows.getFirst().getValues();
        int cacPoIndex = -1;
        int statusIndex = -1;
        for (int i = 0; i < headerCells.size(); i++) {
            String title = cellText(headerCells, i);
            if (cacPoIndex < 0 && HeartOrderConstants.CAC_PO_SOURCE_SHEET_COL_CAC_PO.equals(title)) {
                cacPoIndex = i;
            } else if (statusIndex < 0 && HeartOrderConstants.CAC_PO_SOURCE_SHEET_COL_STATUS.equals(title)) {
                statusIndex = i;
            }
        }
        if (cacPoIndex < 0 || statusIndex < 0) {
            throw new IllegalStateException("「" + HeartOrderConstants.SMART_SHEET_TITLE_CAC_PO_SOURCE + "」子表首行未找到「"
                    + HeartOrderConstants.CAC_PO_SOURCE_SHEET_COL_CAC_PO + "」或「"
                    + HeartOrderConstants.CAC_PO_SOURCE_SHEET_COL_STATUS + "」表头");
        }
        List<CacPoSourceRow> unusedRows = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            List<WeComSheetRangeDataResponse.WeComCellData> cells = rows.get(i) == null ? null : rows.get(i).getValues();
            if (!HeartOrderConstants.CAC_PO_SOURCE_STATUS_UNUSED.equals(cellText(cells, statusIndex))) {
                continue;
            }
            String cacPo = cellText(cells, cacPoIndex);
            if (StringUtils.hasText(cacPo)) {
                unusedRows.add(new CacPoSourceRow(i, cacPo));
            }
        }
        log.info("【{}】CAC PO 源表读取完成, docId={}, sheetId={}, 读取 {} 行, 未使用号码 {} 个",
                HeartOrderLogConstants.LOG_BIZ, docId, sourceSheet.getSheetId(), rows.size(), unusedRows.size());
        return new CacPoSourceSheet(sourceSheet.getSheetId(), statusIndex, unusedRows);
    }

    /**
     * 将本次标记为「已使用」的「CAC PO源」号码恢复为「未使用」
     *
     * @param docId      在线表格 docId
     * @param source     「CAC PO源」子表信息；为 {@code null} 表示本次未标记任何号码
     * @param markedRows 已标记为「已使用」的行下标（从 0 开始，含表头行计数）
     * @return 恢复失败的行下标；全部恢复成功或无需恢复时为空
     */
    private List<Integer> restoreCacPoNumbers(String docId, CacPoSourceSheet source, List<Integer> markedRows) {
        List<Integer> failedRows = new ArrayList<>();
        if (source == null || markedRows.isEmpty()) {
            return failedRows;
        }
        for (Integer rowIndex : markedRows) {
            try {
                weComSheetManager.updateRange(docId, source.sheetId(), rowIndex, source.statusColumn(),
                        List.of(List.of(HeartOrderConstants.CAC_PO_SOURCE_STATUS_UNUSED)), null);
            } catch (Exception e) {
                failedRows.add(rowIndex);
                log.error("【{}】CAC PO 源表状态恢复失败, docId={}, sheetId={}, rowIndex={}",
                        HeartOrderLogConstants.LOG_BIZ, docId, source.sheetId(), rowIndex, e);
            }
        }
        log.info("【{}】CAC PO 源表状态恢复完成, 标记 {} 行, 成功 {} 行, 失败 {} 行",
                HeartOrderLogConstants.LOG_BIZ, markedRows.size(), markedRows.size() - failedRows.size(), failedRows.size());
        return failedRows;
    }

    /**
     * CAC PO 号分配异常告警
     *
     * <p>按在线表格 docId 去重；告警发送异常仅记 ERROR，不影响待建订单写入。</p>
     *
     * @param docId        在线表格 docId，可为空
     * @param context      告警附加上下文（邮件、PO 等定位信息）
     * @param errorMessage 异常说明
     */
    private void alertCacPoAssignFailed(String docId, String context, String errorMessage) {
        String dedupId = StringUtils.hasText(docId) ? docId : "unset";
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_CAC_PO_ASSIGN_FAILED)
                    .context(context)
                    .errorMessage(errorMessage)
                    .dedupId(dedupId)
                    .build());
        } catch (Exception e) {
            log.error("【{}】CAC PO 号分配异常告警发送失败, docId={}, context={}, dedupId={}",
                    HeartOrderLogConstants.LOG_BIZ, docId, context, dedupId, e);
        }
    }

    /**
     * 组装单条记录的「字段名 → 文本值」，空值不写入
     *
     * <p>产品名称命中固定数据时，规格以枚举为准，并补充单箱毛重、密度，净重按 L 列升数 × 密度四舍五入取整；
     * 空箱套数：单件容量 < 20L 的产品默认 5，PO 仅 1 条明细时为 10，>= 20L（含桶装）为 0，特殊备注由人工调整；
     * 净重+纸箱 = 净重 + 单套空箱重量 × 空箱套数，四舍五入取整，任一入参为空时留空；
     * 毛重 = 单箱毛重 × 箱数，向上取整，任一入参为空时留空；
     * 毛重+额外纸箱 = 毛重 + 单套空箱重量 × 空箱套数，四舍五入取整，任一入参为空时留空；
     * 打托方式按本轮写入备注的值判断（不读取在线表格备注列）；
     * 不打托单价 = 打托方式为「打托」时单价扣减打托价差，否则取单价原值，单价为空时留空；
     * 包干费 = 当前行 L ÷ 同一 PO 全部明细 L 合计 × 费用金额，保留两位小数，各行合计约等于费用金额，
     * 费用金额按启运港、大小柜与 PO 明细行数确定，港口或柜型未识别时留空；
     * 中信保 =（总价 − 不打托单价 × L × 扣减系数）× 费率 × 比例系数，保留两位小数，任一入参为空时留空，结果为负时按公式原样写入；
     * USD中信保 = 中信保 ÷ 除数，保留两位小数，中信保为空时留空，结果为负时按公式原样写入；
     * 费用总计 = 包干费 + 中信保 + USD中信保，保留两位小数，任一入参为空时留空，结果可为负；
     * 成本计算 =（总价 − 费用总计 − 总价 × 扣减比例）÷ L，保留两位小数，任一入参为空或 L 为 0 时留空，结果可为负；
     * 成本价 = 成本计算保留两位小数，成本计算为空时留空；
     * 毛利 = 总价 − L × 成本价 − 费用总计，保留两位小数，任一入参为空时留空，结果可为负；
     * 毛利率 = 毛利 ÷ 总价，写成百分比并保留两位小数，毛利为空或总价为空、为 0 时留空，结果可为负；
     * 结算单价 = 单价 × 1.09 × 0.97，保留两位小数，单价为空时留空；
     * USD毛利 = 成本计算 ÷ USD汇率，保留两位小数，成本计算为空或 USD汇率不可用时留空，结果可为负；
     * USD考核价 = 毛利 ÷ USD汇率，保留两位小数，毛利为空或 USD汇率不可用时留空，结果可为负；
     * 目的港优先写勤策港口对象名称，未命中时依次回退解析的目的港原文、目的地原文；体积按升数占比计算。</p>
     *
     * @param po                PO 解析结果
     * @param item              明细行
     * @param dischargePortName 勤策港口对象查询命中的目的港名称，未命中为 {@code null}
     * @param createdAt         本轮写入时刻（yyyy-MM-dd HH:mm:ss）
     * @param usdExchangeRate   本轮读取的 USD 汇率，不可用时为 {@code null}，此时「USD毛利」列留空
     * @return 按表格列顺序排列的字段值
     */
    private Map<String, String> buildRecordValues(HeartPoInfo po, HeartPoItemInfo item,
                                                  String dischargePortName, String createdAt,
                                                  String usdExchangeRate) {
        Map<String, String> values = new LinkedHashMap<>();
        putIfText(values, HeartOrderConstants.SHEET_COL_PO, po.getPoNo());
        String container = resolveContainerLabel(po);
        putIfText(values, HeartOrderConstants.SHEET_COL_CONTAINER, container);
        String remark = StringUtils.hasText(item.getRemark()) ? item.getRemark() : po.getRemark();
        putIfText(values, HeartOrderConstants.SHEET_COL_REMARK, remark);
        String unitPrice = formatDecimal(item.getUnitPrice(), 2);
        putIfText(values, HeartOrderConstants.SHEET_COL_UNIT_PRICE, unitPrice);
        putIfText(values, HeartOrderConstants.SHEET_COL_SETTLEMENT_UNIT_PRICE, resolveSettlementUnitPrice(unitPrice));
        putIfText(values, HeartOrderConstants.SHEET_COL_VOLUME, resolveVolume(po, item));
        putIfText(values, HeartOrderConstants.SHEET_COL_PORT_OF_LOADING, po.getPortOfLoading());
        String packingType = resolvePackingType(remark);
        putIfText(values, HeartOrderConstants.SHEET_COL_PACKING_TYPE, packingType);
        String unitPriceWithoutPallet = resolveUnitPriceWithoutPallet(unitPrice, packingType);
        putIfText(values, HeartOrderConstants.SHEET_COL_UNIT_PRICE_NO_PALLET, unitPriceWithoutPallet);
        putIfText(values, HeartOrderConstants.SHEET_COL_ETD, po.getEtd());
        String liters = formatDecimal(item.getQuantity(), 0);
        putIfText(values, HeartOrderConstants.SHEET_COL_LITERS, liters);
        String lumpSumFee = resolveLumpSumFee(po, liters, container);
        putIfText(values, HeartOrderConstants.SHEET_COL_LUMP_SUM_FEE, lumpSumFee);
        String totalPrice = formatDecimal(item.getAmount(), 2);
        putIfText(values, HeartOrderConstants.SHEET_COL_AMOUNT, totalPrice);
        String sinosure = resolveSinosure(totalPrice, unitPriceWithoutPallet, liters);
        putIfText(values, HeartOrderConstants.SHEET_COL_SINOSURE, sinosure);
        String otherFee = resolveOtherFee(sinosure);
        putIfText(values, HeartOrderConstants.SHEET_COL_OTHER_FEE, otherFee);
        String totalFee = resolveTotalFee(lumpSumFee, sinosure, otherFee);
        putIfText(values, HeartOrderConstants.SHEET_COL_TOTAL_FEE, totalFee);
        String cost = resolveCost(totalPrice, totalFee, liters);
        putIfText(values, HeartOrderConstants.SHEET_COL_COST, cost);
        putIfText(values, HeartOrderConstants.SHEET_COL_USD_GROSS_PROFIT,
                resolveUsdValue(HeartOrderConstants.SHEET_COL_USD_GROSS_PROFIT, cost, usdExchangeRate));
        String costPrice = resolveCostPrice(cost);
        putIfText(values, HeartOrderConstants.SHEET_COL_COST_PRICE, costPrice);
        String grossProfit = resolveGrossProfit(totalPrice, costPrice, liters, totalFee);
        putIfText(values, HeartOrderConstants.SHEET_COL_GROSS_PROFIT, grossProfit);
        putIfText(values, HeartOrderConstants.SHEET_COL_USD_ASSESSMENT_PRICE,
                resolveUsdValue(HeartOrderConstants.SHEET_COL_USD_ASSESSMENT_PRICE, grossProfit, usdExchangeRate));
        putIfText(values, HeartOrderConstants.SHEET_COL_GROSS_MARGIN_RATE, resolveGrossMarginRate(grossProfit, totalPrice));
        String cartons = item.getCartons() == null ? null : String.valueOf(item.getCartons());
        HeartProductFixedDataEnum fixedData = HeartProductFixedDataEnum.match(item.getProductName());
        if (fixedData != null) {
            putIfText(values, HeartOrderConstants.SHEET_COL_SPEC, fixedData.getSpec());
            putIfText(values, HeartOrderConstants.SHEET_COL_CARTON_GROSS_WEIGHT, fixedData.getCartonWeight());
            putIfText(values, HeartOrderConstants.SHEET_COL_DENSITY, fixedData.getDensity());
            String netWeight = resolveNetWeight(liters, fixedData.getDensity());
            String emptyCartons = resolveEmptyCartons(po, fixedData);
            String grossWeight = resolveGrossWeight(fixedData.getCartonWeight(), cartons);
            putIfText(values, HeartOrderConstants.SHEET_COL_NET_WEIGHT, netWeight);
            putIfText(values, HeartOrderConstants.SHEET_COL_EMPTY_CARTONS, emptyCartons);
            putIfText(values, HeartOrderConstants.SHEET_COL_NET_WEIGHT_WITH_CARTON, resolveWeightWithCarton(netWeight, emptyCartons));
            putIfText(values, HeartOrderConstants.SHEET_COL_GROSS_WEIGHT, grossWeight);
            putIfText(values, HeartOrderConstants.SHEET_COL_GROSS_WEIGHT_WITH_CARTON, resolveWeightWithCarton(grossWeight, emptyCartons));
        } else {
            putIfText(values, HeartOrderConstants.SHEET_COL_SPEC, item.getProductCode());
        }
        putIfText(values, HeartOrderConstants.SHEET_COL_SHIPPING_LINE, po.getShippingLine());
        putIfText(values, HeartOrderConstants.SHEET_COL_CARTONS, cartons);
        putIfText(values, HeartOrderConstants.SHEET_COL_PORT_OF_DISCHARGE, resolveDischargePortText(po, dischargePortName));
        putIfText(values, HeartOrderConstants.SHEET_COL_PRODUCT_NAME, item.getProductName());
        putIfText(values, HeartOrderConstants.SHEET_COL_CREATED_TIME, createdAt);
        values.put(HeartOrderConstants.SHEET_COL_ORDER_STATUS, HeartOrderConstants.ORDER_STATUS_PENDING_CONFIRM);
        return values;
    }

    /**
     * 取写入「目的港」列的文本
     *
     * <p>优先用勤策港口对象命中的名称，未命中时依次回退 AI 解析的目的港原文、目的地原文；
     * 三者均为空时该列留空，由必填校验记为建单失败。</p>
     *
     * @param po                PO 解析结果
     * @param dischargePortName 勤策港口对象查询命中的目的港名称，未命中为 {@code null}
     * @return 目的港文本；港口名称、目的港原文、目的地原文均为空时返回 {@code null}
     */
    private String resolveDischargePortText(HeartPoInfo po, String dischargePortName) {
        if (StringUtils.hasText(dischargePortName)) {
            return dischargePortName;
        }
        if (StringUtils.hasText(po.getPortOfDischarge())) {
            return po.getPortOfDischarge();
        }
        return StringUtils.hasText(po.getDestination()) ? po.getDestination() : null;
    }

    /**
     * 查询 PO 的目的港名称（勤策港口对象）
     *
     * <p>关键字依次为 AI 解析的目的港原文、目的地，任一命中即返回港口对象名称；
     * 查询异常仅记 ERROR 并返回 {@code null}，由调用方沿用解析原文，不阻断写表。</p>
     *
     * @param po PO 解析结果
     * @return 命中的港口对象名称；未命中或查询异常时返回 {@code null}
     */
    private String resolveDischargePortName(HeartPoInfo po) {
        List<String> keywords = new ArrayList<>(2);
        if (StringUtils.hasText(po.getPortOfDischarge())) {
            keywords.add(po.getPortOfDischarge().trim());
        }
        if (StringUtils.hasText(po.getDestination())) {
            String destination = po.getDestination().trim();
            if (!keywords.contains(destination)) {
                keywords.add(destination);
            }
        }
        if (keywords.isEmpty()) {
            log.info("【{}】目的港与目的地均为空, 跳过港口对象查询, poNo={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo());
            return null;
        }
        try {
            for (String keyword : keywords) {
                String portName = heartPortService.resolvePortName(keyword, HeartPortConstants.PORT_TYPE_DISCHARGE);
                if (StringUtils.hasText(portName)) {
                    log.info("【{}】目的港对象查询命中, poNo={}, keyword={}, portName={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), keyword, portName);
                    return portName;
                }
            }
        } catch (BizException e) {
            log.error("【{}】目的港对象查询异常, 沿用解析原文, poNo={}, keywords={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), keywords, e);
            return null;
        }
        log.info("【{}】目的港对象未匹配, 沿用解析原文, poNo={}, keywords={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), keywords);
        return null;
    }

    /**
     * 按本轮写入备注的值判断打托方式：忽略大小写包含 pallet 关键字视为打托
     *
     * @param remark 本轮写入「备注」列的值
     * @return 打托 / 不打托
     */
    private String resolvePackingType(String remark) {
        boolean palletized = StringUtils.hasText(remark) && remark.toUpperCase(Locale.ROOT)
                .contains(HeartOrderConstants.PACKING_PALLET_KEYWORD.toUpperCase(Locale.ROOT));
        return palletized ? HeartOrderConstants.PACKING_TYPE_PALLET : HeartOrderConstants.PACKING_TYPE_NO_PALLET;
    }

    /**
     * 计算不打托单价：打托方式为「打托」时单价扣减打托价差，否则取单价原值
     *
     * @param unitPrice   本次写入「单价」列的值
     * @param packingType 本次写入「打托方式」列的值
     * @return 不打托单价文本；单价为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveUnitPriceWithoutPallet(String unitPrice, String packingType) {
        if (!StringUtils.hasText(unitPrice)) {
            log.info("【{}】不打托单价计算跳过, 单价为空, packingType={}", HeartOrderLogConstants.LOG_BIZ, packingType);
            return null;
        }
        if (HeartOrderConstants.PACKING_TYPE_PALLET.equals(packingType)) {
            return new BigDecimal(unitPrice.trim())
                    .subtract(HeartOrderConstants.PALLET_UNIT_PRICE_DIFF)
                    .toPlainString();
        }
        return unitPrice;
    }

    /**
     * 按升数占比计算「体积」：单品总升数 ÷ 页脚总升数 × 柜型系数（小柜 25、大柜 50），四舍五入保留 1 位小数
     *
     * <p>逐行独立取整，各行合计可能与柜型系数存在 0.1 级别偏差，不做行间配平。</p>
     *
     * @param po   PO 解析结果
     * @param item 明细行
     * @return 保留 1 位小数的体积；柜型未识别、升数缺失或总升数为 0 时返回 {@code null}
     */
    private String resolveVolume(HeartPoInfo po, HeartPoItemInfo item) {
        String containerLabel = resolveContainerLabel(po);
        BigDecimal coefficient;
        if (HeartPoRuleConstants.CONTAINER_SMALL.equals(containerLabel)) {
            coefficient = HeartOrderConstants.VOLUME_COEFFICIENT_SMALL;
        } else if (HeartPoRuleConstants.CONTAINER_LARGE.equals(containerLabel)) {
            coefficient = HeartOrderConstants.VOLUME_COEFFICIENT_LARGE;
        } else {
            return null;
        }
        BigDecimal quantity = item.getQuantity();
        BigDecimal totalLiters = po.getTotalLiters();
        if (quantity == null || quantity.signum() <= 0 || totalLiters == null || totalLiters.signum() <= 0) {
            log.info("【{}】升数缺失或为 0, 跳过体积计算, poNo={}, lineNo={}, quantity={}, totalLiters={}",
                    HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), item.getLineNo(), quantity, totalLiters);
            return null;
        }
        return quantity.divide(totalLiters, 10, RoundingMode.HALF_UP)
                .multiply(coefficient)
                .setScale(HeartOrderConstants.VOLUME_SCALE, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 解析「大小柜」标签：20 系列为小柜，40 系列为大柜
     *
     * @param po PO 解析结果
     * @return 小柜 / 大柜；无法识别时返回 {@code null}
     */
    private String resolveContainerLabel(HeartPoInfo po) {
        String containerType = po.getContainerType();
        if (!StringUtils.hasText(containerType)) {
            log.info("【{}】大小柜未识别, 跳过该列, poNo={}, containerType={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), containerType);
            return null;
        }
        String upper = containerType.trim().toUpperCase(Locale.ROOT);
        if (HeartPoRuleConstants.CONTAINER_SMALL_KEYWORDS.stream()
                .anyMatch(keyword -> upper.contains(keyword.toUpperCase(Locale.ROOT)))) {
            return HeartPoRuleConstants.CONTAINER_SMALL;
        }
        if (HeartPoRuleConstants.CONTAINER_LARGE_KEYWORDS.stream()
                .anyMatch(keyword -> upper.contains(keyword.toUpperCase(Locale.ROOT)))) {
            return HeartPoRuleConstants.CONTAINER_LARGE;
        }
        log.info("【{}】大小柜未识别, 跳过该列, poNo={}, containerType={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), containerType);
        return null;
    }

    /**
     * 非空文本写入字段值集合
     *
     * @param values 字段值集合
     * @param title  字段名
     * @param value  字段值
     */
    private void putIfText(Map<String, String> values, String title, String value) {
        if (StringUtils.hasText(value)) {
            values.put(title, value);
        }
    }

    /**
     * 数值按指定小数位四舍五入后转为文本
     *
     * @param value 数值
     * @param scale 小数位
     * @return 文本值，入参为空时返回 {@code null}
     */
    private String formatDecimal(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * 计算净重：L 列升数 × 密度，四舍五入取整
     *
     * @param liters  L 列写入值（已取整的升数文本）
     * @param density 密度文本（KG/L）
     * @return 净重文本；升数或密度为空、非数值时记 INFO 日志并返回 {@code null}，该行净重留空
     */
    private String resolveNetWeight(String liters, String density) {
        if (!StringUtils.hasText(liters) || !StringUtils.hasText(density)) {
            log.info("【{}】净重计算跳过, 升数或密度为空, liters={}, density={}", HeartOrderLogConstants.LOG_BIZ, liters, density);
            return null;
        }
        try {
            return new BigDecimal(liters.trim()).multiply(new BigDecimal(density.trim())).setScale(0, RoundingMode.HALF_UP).toPlainString();
        } catch (NumberFormatException e) {
            log.info("【{}】净重计算跳过, 升数或密度非数值, liters={}, density={}", HeartOrderLogConstants.LOG_BIZ, liters, density);
            return null;
        }
    }

    /**
     * 计算空箱套数：单件容量 < 20L 的产品默认 5，PO 仅有 1 条明细时为 10；>= 20L（含桶装）为 0
     *
     * <p>特殊备注（如不要空箱）不做识别，由人工在在线表格中调整。</p>
     *
     * @param po        PO 解析结果，用于判断明细行数
     * @param fixedData 命中的产品固定数据
     * @return 空箱套数文本；规格无法解析单件容量时记 INFO 日志并返回 {@code null}
     */
    private String resolveEmptyCartons(HeartPoInfo po, HeartProductFixedDataEnum fixedData) {
        BigDecimal unitLiters = fixedData.unitLiters();
        if (unitLiters == null) {
            log.info("【{}】空箱套数计算跳过, 规格无法解析单件容量, poNo={}, product={}, spec={}",
                    HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), fixedData.getProductName(), fixedData.getSpec());
            return null;
        }
        if (unitLiters.compareTo(HeartOrderConstants.EMPTY_CARTON_LARGE_SPEC_LITERS) >= 0) {
            return "0";
        }
        int itemCount = po.getItems() == null ? 0 : po.getItems().size();
        int defaultCount = itemCount == 1
                ? HeartOrderConstants.EMPTY_CARTON_SINGLE_ITEM_DEFAULT
                : HeartOrderConstants.EMPTY_CARTON_DEFAULT;
        return String.valueOf(defaultCount);
    }

    /**
     * 计算重量+纸箱：重量 + 单套空箱重量 × 空箱套数，四舍五入取整（净重+纸箱、毛重+额外纸箱共用）
     *
     * @param weight       重量文本，取本次写入「净重」或「毛重」列的取整值
     * @param emptyCartons 本次写入「空箱套数」列的值
     * @return 重量+纸箱文本；重量或空箱套数为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveWeightWithCarton(String weight, String emptyCartons) {
        if (!StringUtils.hasText(weight) || !StringUtils.hasText(emptyCartons)) {
            log.info("【{}】重量+纸箱计算跳过, 重量或空箱套数为空, weight={}, emptyCartons={}", HeartOrderLogConstants.LOG_BIZ, weight, emptyCartons);
            return null;
        }
        return new BigDecimal(weight.trim())
                .add(HeartOrderConstants.EMPTY_CARTON_WEIGHT_KG.multiply(new BigDecimal(emptyCartons.trim())))
                .setScale(0, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 计算毛重：单箱毛重 × 箱数，向上取整（对应表格公式 ROUNDUP）
     *
     * @param cartonWeight 单箱毛重文本（KG）
     * @param cartons      箱数文本
     * @return 毛重文本；单箱毛重或箱数为空、非数值时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveGrossWeight(String cartonWeight, String cartons) {
        if (!StringUtils.hasText(cartonWeight) || !StringUtils.hasText(cartons)) {
            log.info("【{}】毛重计算跳过, 单箱毛重或箱数为空, cartonWeight={}, cartons={}",
                    HeartOrderLogConstants.LOG_BIZ, cartonWeight, cartons);
            return null;
        }
        try {
            return new BigDecimal(cartonWeight.trim())
                    .multiply(new BigDecimal(cartons.trim()))
                    .setScale(0, RoundingMode.CEILING)
                    .toPlainString();
        } catch (NumberFormatException e) {
            log.info("【{}】毛重计算跳过, 单箱毛重或箱数非数值, cartonWeight={}, cartons={}",
                    HeartOrderLogConstants.LOG_BIZ, cartonWeight, cartons);
            return null;
        }
    }

    /**
     * 记录读取失败日志并构造业务异常，告警由 {@code parseOrder} 统一发送
     *
     * @param docId  在线表格 docId
     * @param reason 失败原因
     * @param cause  原始异常，可为空
     * @return 待抛出的业务异常
     */
    private BizException sheetReadFailure(String docId, String reason, Throwable cause) {
        log.error("【{}】读取待建订单表格失败, docId={}, reason={}", HeartOrderLogConstants.LOG_BIZ, docId, reason, cause);
        return new BizException(ResultCode.INTEGRATION_ERROR, reason, cause);
    }

    /**
     * 提交流程异常统一告警
     *
     * <p>按失败阶段选择告警类型：拉取、解析、表格读取、写入分别复用对应告警；
     * 告警发送异常仅记 ERROR，不影响原异常抛出。</p>
     *
     * @param alertType 告警类型（对应当前失败阶段）
     * @param sheet     待建订单子表布局，可为空
     * @param context   本轮流程上下文，可为空
     * @param cause     失败异常
     */
    private void alertSubmitFailure(WebhookAlertEnum alertType, HeartSheetLayout sheet,
                                    HeartFlowContext context, Exception cause) {
        String docId = sheet == null ? null : sheet.docId();
        String roundId = context == null ? null : context.getRoundId();
        String reason = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        log.error("【{}】Heart 订单提交流程异常终止, roundId={}, docId={}, reason={}", HeartOrderLogConstants.LOG_BIZ, roundId, docId, reason, cause);
        WebhookAlertEnum type = alertType == null ? WebhookAlertEnum.HEART_PO_FLOW_TASK : alertType;
        String dedupId = StringUtils.hasText(docId) ? docId : "unset";
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(type)
                    .context("docId=" + docId + ", roundId=" + roundId)
                    .errorMessage(reason)
                    .dedupId(dedupId)
                    .build());
        } catch (Exception e) {
            log.error("【{}】Heart 订单提交流程异常告警发送失败, dedupId={}", HeartOrderLogConstants.LOG_BIZ, dedupId, e);
        }
    }

    /**
     * PO 明细品名未命中固定数据告警
     *
     * <p>相关明细行照常写入并标记建单失败，同时通知人工处理；告警发送失败仅记 ERROR，不影响同邮件其余 PO 写入。</p>
     *
     * @param mail                  PO 所属邮件
     * @param po                    存在未命中品名明细行的 PO
     * @param unmatchedProductNames 未命中的产品名称（已去重）
     */
    private void alertProductUnmatched(HeartMailDO mail, HeartPoInfo po, List<String> unmatchedProductNames) {
        String dedupId = StringUtils.hasText(po.getPoNo()) ? po.getPoNo() : String.valueOf(mail.getId());
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_PO_FLOW_TASK)
                    .context("mailId=" + mail.getId() + ", poNo=" + po.getPoNo()
                            + ", 未命中品名=" + unmatchedProductNames)
                    .errorMessage("PO 明细品名未命中固定数据, 相关明细行已写入待建订单并标记建单失败, 请核对解析结果或维护 HeartProductFixedDataEnum")
                    .dedupId(dedupId)
                    .build());
        } catch (Exception e) {
            log.error("【{}】PO 品名未命中固定数据告警发送失败, mailId={}, poNo={}, dedupId={}",
                    HeartOrderLogConstants.LOG_BIZ, mail.getId(), po.getPoNo(), dedupId, e);
        }
    }

    @Override
    public HeartMailPullResult triggerMailPull(LocalDateTime startTime, LocalDateTime endTime) {
        HeartFlowContext context = new HeartFlowContext(newRoundId(), startTime, endTime);
        log.info("【{}】收到 Heart 邮件拉取请求, roundId={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
        heartFlowExecutor.execute(context, List.of(new HeartFlowStage(STAGE_PULL, WebhookAlertEnum.HEART_MAIL_PULL_TASK, this::pullMails)));
        return context.getPullResult() == null ? new HeartMailPullResult() : context.getPullResult();
    }

    @Override
    public HeartPoParseRoundResult triggerMailParse(Integer maxPerRound) {
        int limit = maxPerRound == null || maxPerRound <= 0 ? HeartPoParseConstants.PARSE_MAX_PER_ROUND : maxPerRound;
        HeartFlowContext context = new HeartFlowContext(newRoundId(), null, null);
        HeartSheetLayout sheet = null;
        log.info("【{}】收到 Heart 邮件解析请求, roundId={}, maxPerRound={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), limit);
        try {
            List<HeartMailDO> mails = heartPoParseService.listPendingParseMails(limit);
            if (mails.isEmpty()) {
                log.info("【{}】无待解析邮件, 本轮跳过, roundId={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
                return new HeartPoParseRoundResult(0, 0);
            }
            sheet = readPendingOrderSheet();
            RoundWriteStats stats = parseAndWritePendingOrderRecords(sheet, mails, context);
            return new HeartPoParseRoundResult(mails.size(), stats.recordCount());
        } catch (Exception e) {
            alertSubmitFailure(WebhookAlertEnum.HEART_PO_FLOW_TASK, sheet, context, e);
            if (e instanceof BizException bizException) {
                throw bizException;
            }
            throw new BizException(ResultCode.INTEGRATION_ERROR, "Heart 邮件解析流程异常: " + e.getMessage(), e);
        }
    }

    /**
     * 拉取指定区间邮件并入库（含失败邮件重试）
     *
     * <p>开始/结束时间为空时由 Service 基于 Redis 时间游标续拉；
     * 失败明细由 Service 发布事件，由告警监听器统一发送。</p>
     *
     * @param context 流程上下文
     */
    private void pullMails(HeartFlowContext context) {
        HeartMailPullResult result = heartMailService.pullAndSaveMails(
                context.getStartTime(), context.getEndTime(), context.getRoundId());
        context.attachPullResult(result);
        if (result.getSkipReason() != null) {
            log.warn("【{}】邮件拉取被跳过, roundId={}, 原因={}, 锁剩余={}ms",
                    HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), result.getSkipReason(), result.getLockRemainMillis());
            return;
        }
        log.info("【{}】邮件拉取入库完成, roundId={}, 拉取 {} 封, 批次数 {}, 重试 {} 封, 成功 {} 封, 跳过 {} 封, 失败 {} 封, 耗时 {}ms",
                HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), result.getPulled(), result.getBatchCount(),
                result.getRetried(), result.getSuccessCount(), result.getSkipCount(),
                result.getFailureCount(), result.getElapsedMs());
    }

    /**
     * 生成轮次标识
     *
     * @return 轮次标识
     */
    private String newRoundId() {
        return LocalDateTime.now().format(ROUND_ID_FORMATTER);
    }

    /**
     * 汇总本轮待建订单写入结果
     *
     * <p>计数口径为邮件：写入失败的邮件保持原状态待下轮重试，计入失败数；
     * 待处理邮件数达到单轮上限时 {@code hasMore} 为 {@code true}。</p>
     *
     * @param stats 本轮写入统计
     * @return 批量结果，单条明细列表为空
     */
    private HeartOrderBatchSubmitResult buildBatchResult(RoundWriteStats stats) {
        int mailCount = stats.mailCount();
        int successMails = stats.successMails();
        int failedMails = mailCount - successMails;
        if (mailCount == 0) {
            log.info("【{}】无待处理邮件, 跳过", HeartOrderLogConstants.LOG_BIZ);
            return new HeartOrderBatchSubmitResult(HeartOrderConstants.SUBMIT_STATUS_NO_DATA,
                    "无待处理邮件", 0, 0, 0, false, List.of());
        }
        String status;
        if (failedMails == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_SUCCESS;
        } else if (successMails == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_FAILED;
        } else {
            status = HeartOrderConstants.SUBMIT_STATUS_PARTIAL;
        }
        String message = String.format("本轮处理邮件%d封，写入成功%d封，失败%d封，写入记录%d条", mailCount, successMails, failedMails, stats.recordCount());
        log.info("【{}】{}, status={}", HeartOrderLogConstants.LOG_BIZ, message, status);
        return new HeartOrderBatchSubmitResult(status, message, mailCount,
                successMails, failedMails, mailCount >= HeartPoParseConstants.PARSE_MAX_PER_ROUND, List.of());
    }

    /**
     * 计算包干费：当前行 L ÷ 同一 PO 全部明细 L 合计 × 费用金额，保留两位小数
     *
     * <p>费用金额按启运港、大小柜与报关票数确定，PO 内不同产品名称数量 >= 2 按 2 票报关取值；
     * 按 L 占比全额分摊，各行合计约等于费用金额，逐行四舍五入存在 0.01 级偏差。</p>
     *
     * @param po        PO 解析结果
     * @param liters    本次写入「L」列的值
     * @param container 本次写入「大小柜」列的值，未识别为 {@code null}
     * @return 包干费文本；当前行 L 为空、启运港或大小柜未识别、分母为 0 时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveLumpSumFee(HeartPoInfo po, String liters, String container) {
        if (!StringUtils.hasText(liters)) {
            log.info("【{}】包干费计算跳过, 当前行 L 为空, poNo={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo());
            return null;
        }
        BigDecimal fee = resolveLumpSumFeeAmount(po.getPortOfLoading(), container, countProductKinds(po.getItems()) >= 2);
        if (fee == null) {
            log.info("【{}】包干费计算跳过, 启运港或大小柜未识别, poNo={}, portOfLoading={}, container={}",
                    HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), po.getPortOfLoading(), container);
            return null;
        }
        BigDecimal lineLiters = new BigDecimal(liters);
        BigDecimal denominator = resolvePoTotalLiters(po);
        if (denominator.compareTo(BigDecimal.ZERO) == 0) {
            log.info("【{}】包干费计算跳过, 分母为 0, poNo={}, liters={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), liters);
            return null;
        }
        return lineLiters.multiply(fee).divide(denominator, 2, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * 查询包干费金额：按启运港关键字（上海、太仓）与大小柜匹配，太仓港单票与 2 票报关金额相同
     *
     * @param portOfLoading   启运港原文
     * @param container       大小柜（小柜或大柜），未识别为 {@code null}
     * @param twoDeclarations 是否为 2 票报关
     * @return 包干费金额；启运港或大小柜未识别时返回 {@code null}
     */
    private BigDecimal resolveLumpSumFeeAmount(String portOfLoading, String container, boolean twoDeclarations) {
        if (!StringUtils.hasText(container)) {
            return null;
        }
        String port = HeartOrderConstants.normalizePortOfLoading(portOfLoading);
        if (port == null) {
            return null;
        }
        boolean small = HeartPoRuleConstants.CONTAINER_SMALL.equals(container);
        if (HeartOrderConstants.PORT_SHANGHAI.equals(port)) {
            if (small) {
                return twoDeclarations ? HeartOrderConstants.LUMP_SUM_FEE_SHANGHAI_SMALL_TWO_DECLARATIONS
                        : HeartOrderConstants.LUMP_SUM_FEE_SHANGHAI_SMALL;
            }
            return twoDeclarations ? HeartOrderConstants.LUMP_SUM_FEE_SHANGHAI_LARGE_TWO_DECLARATIONS
                    : HeartOrderConstants.LUMP_SUM_FEE_SHANGHAI_LARGE;
        }
        if (HeartOrderConstants.PORT_TAICANG.equals(port)) {
            return small ? HeartOrderConstants.LUMP_SUM_FEE_TAICANG_SMALL : HeartOrderConstants.LUMP_SUM_FEE_TAICANG_LARGE;
        }
        return null;
    }

    /**
     * 统计 PO 内不同产品名称数量（空白名称忽略），作为报关票数判定依据
     *
     * @param items PO 明细
     * @return 不同产品名称种类数，无明细时为 0
     */
    private int countProductKinds(List<HeartPoItemInfo> items) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        return (int) items.stream()
                .map(HeartPoItemInfo::getProductName)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .count();
    }

    /**
     * 汇总同一 PO 全部明细的 L 列写入值，取整口径与单行写入「L」列一致
     *
     * @param po PO 解析结果
     * @return 全部明细 L 合计，无明细时为 0
     */
    private BigDecimal resolvePoTotalLiters(HeartPoInfo po) {
        BigDecimal total = BigDecimal.ZERO;
        if (po.getItems() == null) {
            return total;
        }
        for (HeartPoItemInfo poItem : po.getItems()) {
            if (poItem.getQuantity() != null) {
                total = total.add(new BigDecimal(formatDecimal(poItem.getQuantity(), 0)));
            }
        }
        return total;
    }

    /**
     * 计算中信保：（总价 − 不打托单价 × L × 扣减系数）× 费率 × 比例系数，保留两位小数
     *
     * @param totalPrice             本次写入「总价」列的值
     * @param unitPriceWithoutPallet 本次写入「不打托单价」列的值
     * @param liters                 本次写入「L」列的值
     * @return 中信保文本，按公式计算可为负数；任一入参为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveSinosure(String totalPrice, String unitPriceWithoutPallet, String liters) {
        if (!StringUtils.hasText(totalPrice) || !StringUtils.hasText(unitPriceWithoutPallet) || !StringUtils.hasText(liters)) {
            log.info("【{}】中信保计算跳过, 总价、不打托单价或 L 为空, totalPrice={}, unitPriceWithoutPallet={}, liters={}",
                    HeartOrderLogConstants.LOG_BIZ, totalPrice, unitPriceWithoutPallet, liters);
            return null;
        }
        return new BigDecimal(totalPrice.trim())
                .subtract(new BigDecimal(unitPriceWithoutPallet.trim())
                        .multiply(new BigDecimal(liters.trim()))
                        .multiply(HeartOrderConstants.SINOSURE_DEDUCTION_RATE))
                .multiply(HeartOrderConstants.SINOSURE_PREMIUM_RATE)
                .multiply(HeartOrderConstants.SINOSURE_RATIO)
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 计算 USD中信保：中信保 ÷ 除数，保留两位小数
     *
     * @param sinosure 本次写入「中信保」列的值
     * @return USD中信保文本，中信保为负时结果同样为负；中信保为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveOtherFee(String sinosure) {
        if (!StringUtils.hasText(sinosure)) {
            log.info("【{}】USD中信保计算跳过, 中信保为空, sinosure={}", HeartOrderLogConstants.LOG_BIZ, sinosure);
            return null;
        }
        return new BigDecimal(sinosure.trim())
                .divide(HeartOrderConstants.OTHER_FEE_DIVISOR, 2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 计算费用总计：包干费 + 中信保 + USD中信保，保留两位小数
     *
     * @param lumpSumFee 本次写入「包干费」列的值
     * @param sinosure   本次写入「中信保」列的值
     * @param otherFee   本次写入「USD中信保」列的值
     * @return 费用总计文本，按公式计算可为负数；任一入参为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveTotalFee(String lumpSumFee, String sinosure, String otherFee) {
        if (!StringUtils.hasText(lumpSumFee) || !StringUtils.hasText(sinosure) || !StringUtils.hasText(otherFee)) {
            log.info("【{}】费用总计计算跳过, 包干费、中信保或USD中信保为空, lumpSumFee={}, sinosure={}, otherFee={}",
                    HeartOrderLogConstants.LOG_BIZ, lumpSumFee, sinosure, otherFee);
            return null;
        }
        return new BigDecimal(lumpSumFee.trim())
                .add(new BigDecimal(sinosure.trim()))
                .add(new BigDecimal(otherFee.trim()))
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 计算成本：（总价 − 费用总计 − 总价 × 扣减比例）÷ L，保留两位小数
     *
     * @param totalPrice 本次写入「总价」列的值
     * @param totalFee   本次写入「费用总计」列的值
     * @param liters     本次写入「L」列的值
     * @return 成本文本，按公式计算可为负数；任一入参为空或 L 为 0 时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveCost(String totalPrice, String totalFee, String liters) {
        if (!StringUtils.hasText(totalPrice) || !StringUtils.hasText(totalFee) || !StringUtils.hasText(liters)
                || new BigDecimal(liters.trim()).signum() == 0) {
            log.info("【{}】成本计算跳过, 总价、费用总计或 L 为空或 L 为 0, totalPrice={}, totalFee={}, liters={}",
                    HeartOrderLogConstants.LOG_BIZ, totalPrice, totalFee, liters);
            return null;
        }
        BigDecimal total = new BigDecimal(totalPrice.trim());
        return total.subtract(new BigDecimal(totalFee.trim()))
                .subtract(total.multiply(HeartOrderConstants.COST_DEDUCTION_RATE))
                .divide(new BigDecimal(liters.trim()), 2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 计算成本价：成本计算保留两位小数
     *
     * @param cost 本次写入「成本计算」列的值
     * @return 成本价文本，按公式计算可为负数；成本计算为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveCostPrice(String cost) {
        if (!StringUtils.hasText(cost)) {
            log.info("【{}】成本价计算跳过, 成本计算为空, cost={}", HeartOrderLogConstants.LOG_BIZ, cost);
            return null;
        }
        return new BigDecimal(cost.trim()).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * 计算毛利：总价 − L × 成本价 − 费用总计，保留两位小数
     *
     * @param totalPrice 本次写入「总价」列的值
     * @param costPrice  本次写入「成本价」列的值
     * @param liters     本次写入「L」列的值
     * @param totalFee   本次写入「费用总计」列的值
     * @return 毛利文本，按公式计算可为负数；任一入参为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveGrossProfit(String totalPrice, String costPrice, String liters, String totalFee) {
        if (!StringUtils.hasText(totalPrice) || !StringUtils.hasText(costPrice)
                || !StringUtils.hasText(liters) || !StringUtils.hasText(totalFee)) {
            log.info("【{}】毛利计算跳过, 总价、成本价、L 或费用总计为空, totalPrice={}, costPrice={}, liters={}, totalFee={}",
                    HeartOrderLogConstants.LOG_BIZ, totalPrice, costPrice, liters, totalFee);
            return null;
        }
        return new BigDecimal(totalPrice.trim())
                .subtract(new BigDecimal(liters.trim()).multiply(new BigDecimal(costPrice.trim())))
                .subtract(new BigDecimal(totalFee.trim()))
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 计算毛利率：毛利 ÷ 总价，写成百分比并保留两位小数
     *
     * @param grossProfit 本次写入「毛利」列的值
     * @param totalPrice  本次写入「总价」列的值
     * @return 毛利率百分比文本（带百分号），按公式计算可为负数；毛利为空或总价为空、为 0 时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveGrossMarginRate(String grossProfit, String totalPrice) {
        if (!StringUtils.hasText(grossProfit) || !StringUtils.hasText(totalPrice)
                || new BigDecimal(totalPrice.trim()).signum() == 0) {
            log.info("【{}】毛利率计算跳过, 毛利为空或总价为空或为 0, grossProfit={}, totalPrice={}",
                    HeartOrderLogConstants.LOG_BIZ, grossProfit, totalPrice);
            return null;
        }
        return new BigDecimal(grossProfit.trim())
                .multiply(HeartOrderConstants.PERCENT_COEFFICIENT)
                .divide(new BigDecimal(totalPrice.trim()), 2, RoundingMode.HALF_UP)
                .toPlainString() + "%";
    }

    /**
     * 计算结算单价：单价 × 1.09 × 0.97，保留两位小数
     *
     * @param unitPrice 本次写入「单价」列的值
     * @return 结算单价文本；单价为空时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveSettlementUnitPrice(String unitPrice) {
        if (!StringUtils.hasText(unitPrice)) {
            log.info("【{}】结算单价计算跳过, 单价为空, unitPrice={}", HeartOrderLogConstants.LOG_BIZ, unitPrice);
            return null;
        }
        return new BigDecimal(unitPrice.trim())
                .multiply(HeartOrderConstants.SETTLEMENT_UNIT_PRICE_COEFFICIENT_ONE)
                .multiply(HeartOrderConstants.SETTLEMENT_UNIT_PRICE_COEFFICIENT_TWO)
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 从「数据源」子表读取「USD汇率」的数据源值
     *
     * <p>按子表标题定位「数据源」子表并读取其前两列，首行按表头名定位「数据源」与「数据源值」列，
     * 自第 2 行起查找「数据源」列值为「USD汇率」的行并取其「数据源值」。
     * 子表不存在、读取异常、未找到配置行或取值不是大于 0 的数字时，记日志并发送企微告警后返回 {@code null}，
     * 不阻断待建订单其余列的写入。</p>
     *
     * @param docId 在线表格 docId
     * @return USD 汇率文本；不可用时返回 {@code null}
     */
    private String readUsdExchangeRate(String docId) {
        try {
            WeComSheetPropertiesResponse propertiesResponse = weComSheetManager.getSheetProperties(docId);
            List<WeComSheetProperty> sheetList = propertiesResponse == null || propertiesResponse.getProperties() == null
                    ? List.of() : propertiesResponse.getProperties();
            WeComSheetProperty dataSourceSheet = sheetList.stream()
                    .filter(sheet -> sheet.getTitle() != null
                            && HeartOrderConstants.SMART_SHEET_TITLE_DATA_SOURCE.equals(sheet.getTitle().trim()))
                    .findFirst()
                    .orElse(null);
            if (dataSourceSheet == null) {
                throw new IllegalStateException(
                        "未找到标题为「" + HeartOrderConstants.SMART_SHEET_TITLE_DATA_SOURCE + "」的子表");
            }
            int rowCount = dataSourceSheet.getRowCount() == null ? 0 : dataSourceSheet.getRowCount();
            int readRows = Math.max(rowCount, HeartOrderConstants.DATA_SOURCE_MIN_READ_ROWS);
            WeComSheetRangeDataResponse response = weComSheetManager.getSheetRangeData(docId,
                    dataSourceSheet.getSheetId(), "A1:B" + readRows);
            List<WeComSheetRangeDataResponse.WeComRowData> rows = response == null || response.getGridData() == null
                    || response.getGridData().getRows() == null ? List.of() : response.getGridData().getRows();
            if (rows.isEmpty() || rows.getFirst() == null || rows.getFirst().getValues() == null) {
                throw new IllegalStateException("「数据源」子表首行为空, sheetId=" + dataSourceSheet.getSheetId());
            }
            List<WeComSheetRangeDataResponse.WeComCellData> headerCells = rows.getFirst().getValues();
            int nameIndex = -1;
            int valueIndex = -1;
            for (int i = 0; i < headerCells.size(); i++) {
                String title = cellText(headerCells, i);
                if (nameIndex < 0 && HeartOrderConstants.DATA_SOURCE_SHEET_COL_NAME.equals(title)) {
                    nameIndex = i;
                } else if (valueIndex < 0 && HeartOrderConstants.DATA_SOURCE_SHEET_COL_VALUE.equals(title)) {
                    valueIndex = i;
                }
            }
            if (nameIndex < 0 || valueIndex < 0) {
                throw new IllegalStateException("「数据源」子表首行未找到「"
                        + HeartOrderConstants.DATA_SOURCE_SHEET_COL_NAME + "」或「"
                        + HeartOrderConstants.DATA_SOURCE_SHEET_COL_VALUE + "」表头");
            }
            String usdExchangeRate = null;
            boolean matched = false;
            for (int i = 1; i < rows.size(); i++) {
                List<WeComSheetRangeDataResponse.WeComCellData> cells = rows.get(i) == null ? null : rows.get(i).getValues();
                if (HeartOrderConstants.DATA_SOURCE_ITEM_USD_EXCHANGE_RATE.equals(cellText(cells, nameIndex))) {
                    matched = true;
                    usdExchangeRate = cellText(cells, valueIndex);
                    break;
                }
            }
            if (!matched) {
                throw new IllegalStateException("「数据源」子表未配置「" + HeartOrderConstants.DATA_SOURCE_ITEM_USD_EXCHANGE_RATE + "」");
            }
            if (!StringUtils.hasText(usdExchangeRate)) {
                // 企微接口仅返回文本、链接类型的单元格值，数值类型单元格读到的为空
                throw new IllegalStateException("「" + HeartOrderConstants.DATA_SOURCE_ITEM_USD_EXCHANGE_RATE
                        + "」数据源值为空, 企微接口仅能读取文本类型单元格, 请将「"
                        + HeartOrderConstants.DATA_SOURCE_SHEET_COL_VALUE + "」单元格设为文本格式后重新录入");
            }
            if (new BigDecimal(usdExchangeRate).signum() <= 0) {
                throw new IllegalStateException("「USD汇率」数据源值不大于 0, value=" + usdExchangeRate);
            }
            log.info("【{}】USD汇率读取完成, docId={}, sheetId={}, usdExchangeRate={}",
                    HeartOrderLogConstants.LOG_BIZ, docId, dataSourceSheet.getSheetId(), usdExchangeRate);
            return usdExchangeRate;
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.info("【{}】USD汇率读取终止, 本轮「USD毛利」列留空, docId={}, reason={}", HeartOrderLogConstants.LOG_BIZ, docId, reason);
            log.error("【{}】USD汇率读取失败, docId={}", HeartOrderLogConstants.LOG_BIZ, docId, e);
            alertUsdExchangeRateMissing(docId, reason);
            return null;
        }
    }

    /**
     * 读取行内指定列单元格的文本
     *
     * @param cells 行内单元格列表，可为空
     * @param index 列下标，从 0 开始
     * @return 单元格文本（已去除首尾空白）；越界或无文本时返回 {@code null}
     */
    private String cellText(List<WeComSheetRangeDataResponse.WeComCellData> cells, int index) {
        if (cells == null || index >= cells.size()) {
            return null;
        }
        WeComSheetRangeDataResponse.WeComCellData cell = cells.get(index);
        if (cell == null || cell.getCellValue() == null || cell.getCellValue().getText() == null) {
            return null;
        }
        return cell.getCellValue().getText().trim();
    }

    /**
     * 按 USD 汇率折算：入参值 ÷ USD汇率，保留两位小数（USD毛利 = 成本计算 ÷ USD汇率，USD考核价 = 毛利 ÷ USD汇率）
     *
     * @param columnTitle     结果写入的列名，用于日志定位
     * @param value           参与计算的本次写入值（成本计算 / 毛利）
     * @param usdExchangeRate 本轮读取的 USD 汇率，不可用时为 {@code null}
     * @return 折算结果文本；入参值为空或 USD汇率不可用时记 INFO 日志并返回 {@code null}，该行留空
     */
    private String resolveUsdValue(String columnTitle, String value, String usdExchangeRate) {
        if (!StringUtils.hasText(value) || !StringUtils.hasText(usdExchangeRate)) {
            log.info("【{}】{}计算跳过, 入参值为空或 USD汇率不可用, value={}, usdExchangeRate={}",
                    HeartOrderLogConstants.LOG_BIZ, columnTitle, value, usdExchangeRate);
            return null;
        }
        return new BigDecimal(value.trim())
                .divide(new BigDecimal(usdExchangeRate.trim()), 2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * USD汇率获取失败告警
     *
     * <p>按在线表格 docId 去重；告警发送异常仅记 ERROR，不影响待建订单其余列的写入。</p>
     *
     * @param docId  在线表格 docId，可为空
     * @param reason 失败原因
     */
    private void alertUsdExchangeRateMissing(String docId, String reason) {
        String dedupId = StringUtils.hasText(docId) ? docId : "unset";
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(WebhookAlertEnum.HEART_USD_EXCHANGE_RATE_MISSING)
                    .context("docId=" + docId)
                    .errorMessage(reason)
                    .dedupId(dedupId)
                    .build());
        } catch (Exception e) {
            log.error("【{}】USD汇率获取失败告警发送失败, docId={}, dedupId={}",
                    HeartOrderLogConstants.LOG_BIZ, docId, dedupId, e);
        }
    }

    /**
     * 构建须校验非空的列及其计算依赖列
     *
     * @return 列名 → 计算依赖列（无依赖时为空列表）
     */
    private static Map<String, List<String>> buildRequiredColumnDepends() {
        Map<String, List<String>> depends = new LinkedHashMap<>();
        depends.put(HeartOrderConstants.SHEET_COL_PO, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_CONTAINER, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_UNIT_PRICE, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_SETTLEMENT_UNIT_PRICE, List.of(HeartOrderConstants.SHEET_COL_UNIT_PRICE));
        depends.put(HeartOrderConstants.SHEET_COL_VOLUME, List.of(HeartOrderConstants.SHEET_COL_CONTAINER, HeartOrderConstants.SHEET_COL_LITERS));
        depends.put(HeartOrderConstants.SHEET_COL_PORT_OF_LOADING, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_PACKING_TYPE, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_UNIT_PRICE_NO_PALLET, List.of(HeartOrderConstants.SHEET_COL_UNIT_PRICE));
        depends.put(HeartOrderConstants.SHEET_COL_ETD, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_LITERS, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_LUMP_SUM_FEE, List.of(HeartOrderConstants.SHEET_COL_PORT_OF_LOADING,
                HeartOrderConstants.SHEET_COL_CONTAINER, HeartOrderConstants.SHEET_COL_LITERS));
        depends.put(HeartOrderConstants.SHEET_COL_AMOUNT, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_SINOSURE, List.of(HeartOrderConstants.SHEET_COL_AMOUNT,
                HeartOrderConstants.SHEET_COL_UNIT_PRICE_NO_PALLET, HeartOrderConstants.SHEET_COL_LITERS));
        depends.put(HeartOrderConstants.SHEET_COL_OTHER_FEE, List.of(HeartOrderConstants.SHEET_COL_SINOSURE));
        depends.put(HeartOrderConstants.SHEET_COL_TOTAL_FEE, List.of(HeartOrderConstants.SHEET_COL_LUMP_SUM_FEE,
                HeartOrderConstants.SHEET_COL_SINOSURE, HeartOrderConstants.SHEET_COL_OTHER_FEE));
        depends.put(HeartOrderConstants.SHEET_COL_COST, List.of(HeartOrderConstants.SHEET_COL_AMOUNT,
                HeartOrderConstants.SHEET_COL_TOTAL_FEE, HeartOrderConstants.SHEET_COL_LITERS));
        depends.put(HeartOrderConstants.SHEET_COL_USD_GROSS_PROFIT, List.of(HeartOrderConstants.SHEET_COL_COST,
                HeartOrderConstants.DATA_SOURCE_ITEM_USD_EXCHANGE_RATE));
        depends.put(HeartOrderConstants.SHEET_COL_COST_PRICE, List.of(HeartOrderConstants.SHEET_COL_COST));
        depends.put(HeartOrderConstants.SHEET_COL_GROSS_PROFIT, List.of(HeartOrderConstants.SHEET_COL_AMOUNT,
                HeartOrderConstants.SHEET_COL_COST_PRICE, HeartOrderConstants.SHEET_COL_LITERS, HeartOrderConstants.SHEET_COL_TOTAL_FEE));
        depends.put(HeartOrderConstants.SHEET_COL_USD_ASSESSMENT_PRICE, List.of(HeartOrderConstants.SHEET_COL_GROSS_PROFIT,
                HeartOrderConstants.DATA_SOURCE_ITEM_USD_EXCHANGE_RATE));
        depends.put(HeartOrderConstants.SHEET_COL_GROSS_MARGIN_RATE, List.of(HeartOrderConstants.SHEET_COL_GROSS_PROFIT,
                HeartOrderConstants.SHEET_COL_AMOUNT));
        depends.put(HeartOrderConstants.SHEET_COL_SPEC, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_CARTON_GROSS_WEIGHT, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_DENSITY, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_NET_WEIGHT, List.of(HeartOrderConstants.SHEET_COL_LITERS, HeartOrderConstants.SHEET_COL_DENSITY));
        depends.put(HeartOrderConstants.SHEET_COL_EMPTY_CARTONS, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_NET_WEIGHT_WITH_CARTON, List.of(HeartOrderConstants.SHEET_COL_NET_WEIGHT,
                HeartOrderConstants.SHEET_COL_EMPTY_CARTONS));
        depends.put(HeartOrderConstants.SHEET_COL_GROSS_WEIGHT, List.of(HeartOrderConstants.SHEET_COL_CARTON_GROSS_WEIGHT,
                HeartOrderConstants.SHEET_COL_CARTONS));
        depends.put(HeartOrderConstants.SHEET_COL_GROSS_WEIGHT_WITH_CARTON, List.of(HeartOrderConstants.SHEET_COL_GROSS_WEIGHT,
                HeartOrderConstants.SHEET_COL_EMPTY_CARTONS));
        depends.put(HeartOrderConstants.SHEET_COL_SHIPPING_LINE, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_CARTONS, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_PORT_OF_DISCHARGE, List.of());
        depends.put(HeartOrderConstants.SHEET_COL_PRODUCT_NAME, List.of());
        return Map.copyOf(depends);
    }

    /**
     * 单条待写入记录及其建单失败原因
     *
     * @param values      待写入字段值（表头列名 → 文本值）
     * @param failReasons 建单失败原因（列名 → 原因），无失败时为空
     */
    private record WriteRecord(Map<String, String> values, Map<String, String> failReasons) {
    }

    /**
     * 单行待写入「待建订单」的数据及其样式类别
     *
     * @param values  待写入字段值（表头列名 → 文本值）
     * @param summary 是否为汇总行，{@code true} 时写入加粗样式
     */
    private record WriteLine(Map<String, String> values, boolean summary) {
    }

    /**
     * 单个 PO 的待写入记录
     *
     * @param poNo    PO 号
     * @param records 该 PO 全部明细行的待写入记录
     */
    private record PoWriteRecords(String poNo, List<WriteRecord> records) {

        /**
         * 判断该 PO 是否存在建单失败的明细行
         *
         * @return 任一明细行存在失败原因时为 {@code true}
         */
        boolean failed() {
            return records.stream().anyMatch(record -> !record.failReasons().isEmpty());
        }
    }

    /**
     * 单封邮件的待写入计划
     *
     * @param mail     待写入邮件
     * @param poInfos  邮件的 AI 解析结果
     * @param poGroups 按 PO 号升序排列的 PO 记录组
     * @param records  按明细行、汇总行顺序拼接的待写入行
     * @param sortPoNo 排序键：封内首个非空 PO 号，用于本轮按 PO 号升序写入
     */
    private record MailWritePlan(HeartMailDO mail, List<HeartPoInfo> poInfos, List<PoWriteRecords> poGroups,
                                 List<WriteLine> records, String sortPoNo) {
    }

    /**
     * 「CAC PO源」子表中一个状态为「未使用」的号码
     *
     * @param rowIndex 行下标（从 0 开始，首行表头为 0）
     * @param cacPo    CAC PO 号
     */
    private record CacPoSourceRow(int rowIndex, String cacPo) {
    }

    /**
     * 「CAC PO源」子表读取结果
     *
     * @param sheetId      子表 ID
     * @param statusColumn 「状态」列下标（从 0 开始）
     * @param unusedRows   状态为「未使用」的号码行（按行序）
     */
    private record CacPoSourceSheet(String sheetId, int statusColumn, List<CacPoSourceRow> unusedRows) {
    }

    /**
     * 本次 CAC PO 号分配结果
     *
     * @param source     「CAC PO源」子表信息；未读取源表时为 {@code null}
     * @param markedRows 本次已标记为「已使用」的行下标（从 0 开始），用于待建订单写入失败时恢复
     */
    private record CacPoAssignment(CacPoSourceSheet source, List<Integer> markedRows) {
    }

    /**
     * 本轮待建订单写入统计
     *
     * @param mailCount    本轮待处理邮件数
     * @param successMails 写入成功的邮件数
     * @param recordCount  实际写入记录数
     */
    private record RoundWriteStats(int mailCount, int successMails, int recordCount) {
    }
}
