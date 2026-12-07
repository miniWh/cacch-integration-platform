package com.cacch.integration.manager.heart.api.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartOrderConstants;
import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.constant.heart.HeartPoRuleConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.dto.heart.HeartOrderCreateResult;
import com.cacch.integration.common.dto.heart.HeartOrderItemSubmitResult;
import com.cacch.integration.common.dto.heart.HeartOrderSubmitResult;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import com.cacch.integration.common.event.heart.HeartPoBlockedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartMailDO;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.integration.heart.client.dto.HeartPoInfo;
import com.cacch.integration.integration.heart.client.dto.HeartPoItemInfo;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComAddRecordsResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComFieldInfo;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComGetFieldsResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComGetRecordsResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComGetSheetResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComRecordWriteItem;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComSheetInfo;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.manager.heart.api.IHeartOrderFlowManager;
import com.cacch.integration.manager.wecom.api.IWeComSmartSheetManager;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import com.cacch.integration.manager.heart.flow.HeartFlowContext;
import com.cacch.integration.manager.heart.flow.HeartFlowExecutor;
import com.cacch.integration.manager.heart.flow.HeartFlowStage;
import com.cacch.integration.service.heart.api.IHeartAttachmentService;
import com.cacch.integration.service.heart.api.IHeartBomVersionService;
import com.cacch.integration.service.heart.api.IHeartCreditService;
import com.cacch.integration.service.heart.api.IHeartMailService;
import com.cacch.integration.service.heart.api.IHeartOrderCreateService;
import com.cacch.integration.service.heart.api.IHeartPoParseService;
import com.cacch.integration.service.heart.api.IHeartPoValidateService;
import com.cacch.integration.service.heart.api.IHeartPortService;
import com.cacch.integration.service.heart.api.IHeartSerialNoService;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Heart 客户 PO 订单流程编排实现
 *
 * <p>一次调用按「认领 → 取号 → 附件/港口 → BOM → 信用余额 → 建单」串行处理多条待处理 PO，
 * 单轮最多 {@code SUBMIT_MAX_PER_ROUND} 条，单条失败不影响其余记录。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeartOrderFlowManagerImpl implements IHeartOrderFlowManager {

    /**
     * 备注最大长度，与 remark 列宽一致
     */
    private static final int REMARK_MAX_LENGTH = 1000;

    /**
     * 轮次标识格式，用于企微告警按轮次去重
     */
    private static final DateTimeFormatter ROUND_ID_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    /**
     * 阶段：邮件拉取入库
     */
    private static final String STAGE_PULL = "mail-pull";

    private final HeartPoMapper heartPoMapper;

    private final IHeartSerialNoService heartSerialNoService;

    private final IHeartPortService heartPortService;

    private final IHeartAttachmentService heartAttachmentService;

    private final IHeartBomVersionService heartBomVersionService;

    private final IHeartCreditService heartCreditService;

    private final IHeartOrderCreateService heartOrderCreateService;

    private final IHeartMailService heartMailService;

    private final IHeartPoParseService heartPoParseService;

    private final IHeartPoValidateService heartPoValidateService;

    private final HeartFlowExecutor heartFlowExecutor;

    private final ApplicationEventPublisher applicationEventPublisher;

    private final HeartProperties heartProperties;

    private final IWeComSmartSheetManager weComSmartSheetManager;

    private final IWeComWebhookManager weComWebhookManager;

    @Override
    public HeartOrderBatchSubmitResult submitOrder(LocalDateTime startTime, LocalDateTime endTime) {
        PendingOrderSheet sheet = null;
        HeartFlowContext context = null;
        WebhookAlertEnum stage = WebhookAlertEnum.HEART_MAIL_PULL_TASK;
        try {
            context = new HeartFlowContext(newRoundId(), startTime, endTime);
            log.info("【{}】收到 ESB Heart 订单提交请求, roundId={}, startTime={}, endTime={}",
                    HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), startTime, endTime);
            // 1. 先拉取邮件入库，避免无新邮件时调用无关接口
            pullMails(context);
            // 2. 无待解析邮件直接返回
            stage = WebhookAlertEnum.HEART_MAIL_PARSE_TASK;
            List<HeartMailDO> mails = heartPoParseService.listPendingParseMails(
                    HeartPoParseConstants.PARSE_MAX_PER_ROUND);
            if (mails.isEmpty()) {
                log.info("【{}】无待解析邮件, 本轮跳过, roundId={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
                return buildBatchResult(List.of(), 0, 0, false);
            }
            // 3. 读取「待建订单」子表
            stage = WebhookAlertEnum.HEART_PO_SHEET_READ_FAILED;
            sheet = readPendingOrderSheet();
            // 4. AI 解析（不落库）→ 按明细展开写入在线表格 → 标记邮件已解析
            stage = WebhookAlertEnum.HEART_PO_FLOW_TASK;
            parseAndWritePendingOrderRecords(sheet, mails, context);
            return buildBatchResult(List.of(), 0, 0, false);
        } catch (Exception e) {
            alertSubmitFailure(stage, sheet, context, e);
            if (e instanceof BizException bizException) {
                throw bizException;
            }
            throw new BizException(ResultCode.INTEGRATION_ERROR, "Heart 订单提交流程异常: " + e.getMessage(), e);
        }
        /*
        HeartFlowContext context = new HeartFlowContext(newRoundId(), startTime, endTime);
        long begin = System.currentTimeMillis();
        log.info("【{}】收到 ESB Heart 订单提交请求, roundId={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
        heartFlowExecutor.execute(context, List.of(
                new HeartFlowStage(STAGE_PULL, WebhookAlertEnum.HEART_MAIL_PULL_TASK, this::pullMails),
                new HeartFlowStage(STAGE_PARSE, WebhookAlertEnum.HEART_MAIL_PARSE_TASK,
                        ctx -> parseMails(ctx, HeartPoParseConstants.PARSE_MAX_PER_ROUND)),
                new HeartFlowStage(STAGE_VALIDATE, WebhookAlertEnum.HEART_PO_FLOW_TASK, this::validatePos),
                new HeartFlowStage(STAGE_SUBMIT, WebhookAlertEnum.HEART_PO_FLOW_TASK, this::submitPendingPos)));
        log.info("【{}】本轮订单提交完成, roundId={}, 成功={} 条, 失败={} 条, 是否还有剩余={}, 耗时={}ms",
                HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), context.getSuccessCount(),
                context.getFailedCount(), context.isHasMore(), System.currentTimeMillis() - begin);
        return buildBatchResult(context.getSubmitItems(), context.getSuccessCount(),
                context.getFailedCount(), context.isHasMore());
        */
    }

    /**
     * 读取「待建订单」子表信息
     *
     * <p>读取顺序：子表列表 → 按标题精确定位子表 → 字段列 → 记录总数；
     * 任一环节失败抛出业务异常，由 {@code submitOrder} 统一告警并阻塞后续流程。</p>
     *
     * @return 待建订单子表信息（docId、sheetId、字段列表）
     * @throws BizException 智能表格未配置或读取失败
     */
    private PendingOrderSheet readPendingOrderSheet() {
        String docId = heartProperties.getSmartSheet() == null ? null : heartProperties.getSmartSheet().getDocId();
        if (!StringUtils.hasText(docId)) {
            throw sheetReadFailure(null, "未配置 heart.smart-sheet.doc-id", null);
        }
        try {
            WeComGetSheetResponse sheetResponse = weComSmartSheetManager.getSheets(docId, null, true);
            List<WeComSheetInfo> sheetList = sheetResponse == null || sheetResponse.getSheetList() == null
                    ? List.of() : sheetResponse.getSheetList();
            log.info("【{}】智能表格子表列表读取完成, docId={}, 子表数={}", HeartOrderLogConstants.LOG_BIZ, docId, sheetList.size());
            for (WeComSheetInfo sheet : sheetList) {
                log.info("【{}】子表信息, sheetId={}, title={}, type={}, visible={}",
                        HeartOrderLogConstants.LOG_BIZ, sheet.getSheetId(), sheet.getTitle(),
                        sheet.getType(), sheet.getVisible());
            }
            WeComSheetInfo targetSheet = sheetList.stream()
                    .filter(sheet -> sheet.getTitle() != null
                            && HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER.equals(sheet.getTitle().trim()))
                    .findFirst()
                    .orElse(null);
            if (targetSheet == null) {
                throw new BizException(ResultCode.INTEGRATION_ERROR,
                        "未找到标题为「" + HeartOrderConstants.SMART_SHEET_TITLE_PENDING_ORDER + "」的子表");
            }
            log.info("【{}】命中待建订单子表, docId={}, sheetId={}, type={}",
                    HeartOrderLogConstants.LOG_BIZ, docId, targetSheet.getSheetId(), targetSheet.getType());

            WeComGetFieldsResponse fieldsResponse = weComSmartSheetManager.getFields(docId,
                    targetSheet.getSheetId(), 0, HeartOrderConstants.SMART_SHEET_PAGE_SIZE);
            List<WeComFieldInfo> fields = fieldsResponse == null || fieldsResponse.getFields() == null
                    ? List.of() : fieldsResponse.getFields();
            log.info("【{}】待建订单子表字段读取完成, sheetId={}, 字段数={}",
                    HeartOrderLogConstants.LOG_BIZ, targetSheet.getSheetId(), fields.size());
            for (WeComFieldInfo field : fields) {
                log.info("【{}】字段信息, fieldId={}, fieldTitle={}, fieldType={}",
                        HeartOrderLogConstants.LOG_BIZ, field.getFieldId(), field.getFieldTitle(), field.getFieldType());
            }

            WeComGetRecordsResponse recordsResponse = weComSmartSheetManager.getRecords(docId,
                    targetSheet.getSheetId(), 0, HeartOrderConstants.SMART_SHEET_PAGE_SIZE);
            int total = recordsResponse == null || recordsResponse.getTotal() == null
                    ? 0 : recordsResponse.getTotal();
            log.info("【{}】待建订单子表记录读取完成, sheetId={}, 记录总数={}",
                    HeartOrderLogConstants.LOG_BIZ, targetSheet.getSheetId(), total);
            return new PendingOrderSheet(docId, targetSheet.getSheetId(), fields);
        } catch (BizException e) {
            throw sheetReadFailure(docId, e.getMessage(), e);
        } catch (Exception e) {
            throw sheetReadFailure(docId, "读取待建订单表格异常: " + e.getMessage(), e);
        }
    }

    /**
     * AI 解析待处理邮件并按明细展开写入「待建订单」子表
     *
     * <p>数据来源为已入库邮件，解析结果不落库；仅写入成功的邮件标记为已解析。
     * 每条明细一行、主表字段每行重复；按字段名解析 fieldId，未匹配列与空值跳过；
     * 无有效待写入记录按解析失败处理（累计重试次数，超限转人工复核）；
     * 写入失败仅记日志并保持邮件原状态，下轮重试，不阻断同轮其余邮件。</p>
     *
     * @param sheet   待建订单子表信息
     * @param mails   待解析邮件列表
     * @param context 本轮流程上下文
     * @return 实际写入记录数
     */
    private int parseAndWritePendingOrderRecords(PendingOrderSheet sheet, List<HeartMailDO> mails,
                                                 HeartFlowContext context) {
        Map<String, String> titleToFieldId = buildTitleToFieldId(sheet.fields());
        int processedMails = 0;
        int totalRecords = 0;
        int written = 0;
        for (HeartMailDO mail : mails) {
            List<HeartPoInfo> poInfos = heartPoParseService.parseMailForSheet(mail, context.getRoundId());
            if (poInfos.isEmpty()) {
                continue;
            }
            List<WeComRecordWriteItem> records = buildWriteRecords(titleToFieldId, poInfos);
            if (records.isEmpty()) {
                int itemCount = poInfos.stream().mapToInt(po -> po.getItems() == null ? 0 : po.getItems().size()).sum();
                log.info("【{}】邮件无有效待写入记录, 标记解析失败, mailId={}, PO {} 条, 明细 {} 条",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), poInfos.size(), itemCount);
                heartPoParseService.markMailParseFailed(mail, context.getRoundId(),
                        "解析结果无有效待写入记录, PO " + poInfos.size() + " 条, 明细 " + itemCount + " 条");
                continue;
            }
            int responseCount;
            try {
                WeComAddRecordsResponse response = weComSmartSheetManager.addRecords(sheet.docId(), sheet.sheetId(), records);
                responseCount = response == null || response.getRecords() == null ? 0 : response.getRecords().size();
            } catch (Exception e) {
                log.error("【{}】待建订单写入失败, 跳过该邮件, mailId={}, 待写入={} 条",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), records.size(), e);
                continue;
            }
            if (responseCount != records.size()) {
                log.error("【{}】待建订单写入记录数不一致, 跳过该邮件, mailId={}, 待写入={}, 实际={}",
                        HeartOrderLogConstants.LOG_BIZ, mail.getId(), records.size(), responseCount);
                continue;
            }
            heartPoParseService.markMailParsed(mail.getId());
            processedMails++;
            totalRecords += records.size();
            written += responseCount;
            log.info("【{}】单封邮件写入完成, mailId={}, PO {} 条, 写入记录 {} 条, sheetId={}",
                    HeartOrderLogConstants.LOG_BIZ, mail.getId(), poInfos.size(),
                    records.size(), sheet.sheetId());
        }
        log.info("【{}】待建订单写入完成, 待处理邮件 {} 封, 成功 {} 封, 待写入记录 {} 条, 实际写入 {} 条, sheetId={}",
                HeartOrderLogConstants.LOG_BIZ, mails.size(), processedMails,
                totalRecords, written, sheet.sheetId());
        return written;
    }

    /**
     * 构建「字段名 → fieldId」映射
     *
     * @param fields 子表字段列表
     * @return 字段名（去空格）到 fieldId 的映射
     */
    private Map<String, String> buildTitleToFieldId(List<WeComFieldInfo> fields) {
        Map<String, String> titleToFieldId = new HashMap<>();
        for (WeComFieldInfo field : fields) {
            if (StringUtils.hasText(field.getFieldTitle())) {
                titleToFieldId.putIfAbsent(field.getFieldTitle().trim(), field.getFieldId());
            }
        }
        return titleToFieldId;
    }

    /**
     * 将 AI 解析结果按明细展开为待写入记录
     *
     * @param titleToFieldId 字段名 → fieldId 映射
     * @param poInfos        AI 解析结果
     * @return 待写入记录列表
     */
    private List<WeComRecordWriteItem> buildWriteRecords(Map<String, String> titleToFieldId,
                                                         List<HeartPoInfo> poInfos) {
        List<WeComRecordWriteItem> records = new ArrayList<>();
        int recordNo = 0;
        int skipped = 0;
        for (HeartPoInfo po : poInfos) {
            List<HeartPoItemInfo> items = po.getItems() == null ? List.of() : po.getItems();
            if (items.isEmpty()) {
                log.info("【{}】PO 无明细行, 跳过写入, poNo={}", HeartOrderLogConstants.LOG_BIZ, po.getPoNo());
                continue;
            }
            for (HeartPoItemInfo item : items) {
                recordNo++;
                WeComRecordWriteItem record = buildWriteItem(titleToFieldId, po, item, recordNo);
                if (record == null) {
                    skipped++;
                } else {
                    records.add(record);
                }
            }
        }
        log.info("【{}】待写入记录组装完成, PO {} 条, 明细 {} 条, 有效记录 {} 条, 跳过 {} 条",
                HeartOrderLogConstants.LOG_BIZ, poInfos.size(), recordNo, records.size(), skipped);
        return records;
    }

    /**
     * 组装单条待写入记录，按字段名解析 fieldId
     *
     * @param titleToFieldId 字段名 → fieldId 映射
     * @param po             PO 解析结果
     * @param item           明细行
     * @param recordNo       记录序号
     * @return 待写入记录；无任何可写字段时返回 {@code null}
     */
    private WeComRecordWriteItem buildWriteItem(Map<String, String> titleToFieldId, HeartPoInfo po,
                                                HeartPoItemInfo item, int recordNo) {
        Map<String, String> titleValues = buildRecordValues(po, item);
        Map<String, Object> values = new LinkedHashMap<>();
        int skipped = 0;
        for (Map.Entry<String, String> entry : titleValues.entrySet()) {
            String fieldId = titleToFieldId.get(entry.getKey());
            if (!StringUtils.hasText(fieldId)) {
                log.info("【{}】未找到映射列, 已跳过, title={}, poNo={}, lineNo={}",
                        HeartOrderLogConstants.LOG_BIZ, entry.getKey(), po.getPoNo(), item.getLineNo());
                skipped++;
                continue;
            }
            values.put(fieldId, entry.getValue());
            log.info("【{}】待写入字段, title={}, value={}, fieldId={}",
                    HeartOrderLogConstants.LOG_BIZ, entry.getKey(), entry.getValue(), fieldId);
        }
        if (values.isEmpty()) {
            log.info("【{}】记录无可写字段, 跳过该记录, 序号={}, poNo={}, lineNo={}",
                    HeartOrderLogConstants.LOG_BIZ, recordNo, po.getPoNo(), item.getLineNo());
            return null;
        }
        log.info("【{}】待写入记录, 序号={}, poNo={}, lineNo={}, 字段数={}, 未匹配列数={}",
                HeartOrderLogConstants.LOG_BIZ, recordNo, po.getPoNo(), item.getLineNo(), values.size(), skipped);
        return WeComRecordWriteItem.builder().values(values).build();
    }

    /**
     * 组装单条记录的「字段名 → 文本值」，空值不写入
     *
     * @param po   PO 解析结果
     * @param item 明细行
     * @return 按表格列顺序排列的字段值
     */
    private Map<String, String> buildRecordValues(HeartPoInfo po, HeartPoItemInfo item) {
        Map<String, String> values = new LinkedHashMap<>();
        putIfText(values, HeartOrderConstants.SHEET_COL_PO, po.getPoNo());
        putIfText(values, HeartOrderConstants.SHEET_COL_CONTAINER, resolveContainerLabel(po));
        putIfText(values, HeartOrderConstants.SHEET_COL_REMARK,
                StringUtils.hasText(item.getRemark()) ? item.getRemark() : po.getRemark());
        putIfText(values, HeartOrderConstants.SHEET_COL_UNIT_PRICE, formatDecimal(item.getUnitPrice(), 2));
        putIfText(values, HeartOrderConstants.SHEET_COL_VOLUME, formatDecimal(item.getVolume(), 2));
        putIfText(values, HeartOrderConstants.SHEET_COL_PORT_OF_LOADING, po.getPortOfLoading());
        putIfText(values, HeartOrderConstants.SHEET_COL_PACKING_TYPE, po.getPackingType());
        putIfText(values, HeartOrderConstants.SHEET_COL_ETD, po.getEtd());
        putIfText(values, HeartOrderConstants.SHEET_COL_LITERS, formatDecimal(item.getQuantity(), 0));
        putIfText(values, HeartOrderConstants.SHEET_COL_AMOUNT, formatDecimal(item.getAmount(), 2));
        putIfText(values, HeartOrderConstants.SHEET_COL_SPEC, item.getProductCode());
        putIfText(values, HeartOrderConstants.SHEET_COL_SHIPPING_LINE, po.getShippingLine());
        putIfText(values, HeartOrderConstants.SHEET_COL_CARTONS,
                item.getCartons() == null ? null : String.valueOf(item.getCartons()));
        putIfText(values, HeartOrderConstants.SHEET_COL_PORT_OF_DISCHARGE, po.getPortOfDischarge());
        putIfText(values, HeartOrderConstants.SHEET_COL_PRODUCT_NAME, item.getProductName());
        return values;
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
            log.info("【{}】大小柜未识别, 跳过该列, poNo={}, containerType={}",
                    HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), containerType);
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
        log.info("【{}】大小柜未识别, 跳过该列, poNo={}, containerType={}",
                HeartOrderLogConstants.LOG_BIZ, po.getPoNo(), containerType);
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
     * 记录读取失败日志并构造业务异常，告警由 {@code submitOrder} 统一发送
     *
     * @param docId  智能表格 docId
     * @param reason 失败原因
     * @param cause  原始异常，可为空
     * @return 待抛出的业务异常
     */
    private BizException sheetReadFailure(String docId, String reason, Throwable cause) {
        log.error("【{}】读取待建订单表格失败, docId={}, reason={}",
                HeartOrderLogConstants.LOG_BIZ, docId, reason, cause);
        return new BizException(ResultCode.INTEGRATION_ERROR, reason, cause);
    }

    /**
     * 提交流程异常统一告警
     *
     * <p>按失败阶段选择告警类型：拉取、解析、表格读取、写入分别复用对应告警；
     * 告警发送异常仅记 ERROR，不影响原异常抛出。</p>
     *
     * @param alertType 告警类型（对应当前失败阶段）
     * @param sheet     待建订单子表信息，可为空
     * @param context   本轮流程上下文，可为空
     * @param cause     失败异常
     */
    private void alertSubmitFailure(WebhookAlertEnum alertType, PendingOrderSheet sheet,
                                    HeartFlowContext context, Exception cause) {
        String docId = sheet == null ? null : sheet.docId();
        String roundId = context == null ? null : context.getRoundId();
        String reason = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        log.error("【{}】Heart 订单提交流程异常终止, roundId={}, docId={}, reason={}",
                HeartOrderLogConstants.LOG_BIZ, roundId, docId, reason, cause);
        WebhookAlertEnum type = alertType == null ? WebhookAlertEnum.HEART_PO_FLOW_TASK : alertType;
        String dedupId = StringUtils.hasText(docId) ? docId : "unset";
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(type)
                    .context("docId=" + docId + ", roundId=" + roundId)
                    .errorMessage(reason)
                    .dedupId(dedupId)
                    .build());
        } catch (Exception e) {
            log.error("【{}】Heart 订单提交流程异常告警发送失败, dedupId={}",
                    HeartOrderLogConstants.LOG_BIZ, dedupId, e);
        }
    }

    @Override
    public HeartMailPullResult triggerMailPull(LocalDateTime startTime, LocalDateTime endTime) {
        HeartFlowContext context = new HeartFlowContext(newRoundId(), startTime, endTime);
        log.info("【{}】收到 Heart 邮件拉取请求, roundId={}", HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
        heartFlowExecutor.execute(context, List.of(
                new HeartFlowStage(STAGE_PULL, WebhookAlertEnum.HEART_MAIL_PULL_TASK, this::pullMails)));
        return context.getPullResult() == null ? new HeartMailPullResult() : context.getPullResult();
    }

    @Override
    public HeartPoParseRoundResult triggerMailParse(Integer maxPerRound) {
        int limit = maxPerRound == null || maxPerRound <= 0
                ? HeartPoParseConstants.PARSE_MAX_PER_ROUND : maxPerRound;
        HeartFlowContext context = new HeartFlowContext(newRoundId(), null, null);
        PendingOrderSheet sheet = null;
        log.info("【{}】收到 Heart 邮件解析请求, roundId={}, maxPerRound={}",
                HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), limit);
        try {
            List<HeartMailDO> mails = heartPoParseService.listPendingParseMails(limit);
            if (mails.isEmpty()) {
                log.info("【{}】无待解析邮件, 本轮跳过, roundId={}",
                        HeartOrderLogConstants.LOG_BIZ, context.getRoundId());
                return new HeartPoParseRoundResult(0, 0);
            }
            sheet = readPendingOrderSheet();
            int written = parseAndWritePendingOrderRecords(sheet, mails, context);
            return new HeartPoParseRoundResult(mails.size(), written);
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
        log.info("【{}】邮件拉取入库完成, roundId={}, 拉取 {} 封, 批次数 {}, 重试 {} 封, 成功 {} 封, 跳过 {} 封, 失败 {} 封, 耗时 {}ms",
                HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), result.getPulled(), result.getBatchCount(),
                result.getRetried(), result.getSuccessCount(), result.getSkipCount(),
                result.getFailureCount(), result.getElapsedMs());
    }

    /**
     * 对待校验 PO 执行规则校验
     *
     * <p>校验失败转人工复核、单条校验异常均发布事件，由告警监听器统一发送。</p>
     *
     * @param context 流程上下文
     */
    private void validatePos(HeartFlowContext context) {
        int passed = heartPoValidateService.validatePendingPos(HeartPoRuleConstants.VALIDATE_MAX_PER_ROUND,
                context.getRoundId());
        log.info("【{}】PO 规则校验完成, roundId={}, 通过 {} 条",
                HeartOrderLogConstants.LOG_BIZ, context.getRoundId(), passed);
    }

    /**
     * 建单阶段：循环认领并处理待建单 PO
     *
     * @param context 流程上下文
     */
    private void submitPendingPos(HeartFlowContext context) {
        Set<Long> processedIds = new HashSet<>();
        while (context.getSubmitItems().size() < HeartOrderConstants.SUBMIT_MAX_PER_ROUND) {
            HeartPoDO pending = selectPendingPo(processedIds);
            if (pending == null) {
                break;
            }
            Long poId = pending.getId();
            // 已处理的 PO 不再重复取到，避免失败记录（状态未变）在同一轮内反复占位
            processedIds.add(poId);
            String token = UUID.randomUUID().toString();
            if (!claim(poId, token)) {
                log.info("【{}】PO 已被其他请求认领, 跳过, poId={}, poNo={}",
                        HeartOrderLogConstants.LOG_BIZ, poId, pending.getPoNo());
                continue;
            }
            context.recordSubmitItem(processOne(pending, token));
        }
        context.markHasMore(context.getSubmitItems().size() >= HeartOrderConstants.SUBMIT_MAX_PER_ROUND
                && selectPendingPo(processedIds) != null);
        publishPoBlockedEvents(context);
    }

    /**
     * 发布 PO 阻断事件，由告警监听器区分人工复核与建单失败
     *
     * @param context 流程上下文
     */
    private void publishPoBlockedEvents(HeartFlowContext context) {
        for (HeartOrderItemSubmitResult item : context.getSubmitItems()) {
            if (HeartOrderConstants.SUBMIT_STATUS_SUCCESS.equals(item.status())) {
                continue;
            }
            HeartPoDO current = heartPoMapper.selectById(item.poId());
            boolean manualReview = current != null
                    && HeartPoProcessStatusConstants.MANUAL_REVIEW.equals(current.getProcessStatus());
            applicationEventPublisher.publishEvent(new HeartPoBlockedEvent(context.getRoundId(),
                    item.poNo(), item.cacPoNo(), item.status(), item.message(), manualReview));
        }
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
     * 查询最早创建的一条待处理 PO
     *
     * <p>待处理范围：待取号、待港口解析、待信用余额查询、待建单、建单认领超时；
     * 排除本轮已处理的 PO，以及已被认领且未超时的 PO。</p>
     *
     * @param excludeIds 本轮已处理的 PO 主键集合
     * @return 待处理 PO，无数据时返回 {@code null}
     */
    private HeartPoDO selectPendingPo(Set<Long> excludeIds) {
        return heartPoMapper.selectOne(Wrappers.<HeartPoDO>lambdaQuery()
                .and(wrapper -> wrapper
                        // 待取号（客户已解析且无 CAC PO 号）
                        .nested(w -> w.eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CUSTOMER_RESOLVED)
                                .and(cac -> cac.isNull(HeartPoDO::getCacPoNo).or().eq(HeartPoDO::getCacPoNo, "")))
                        // 已取号、待港口解析（港口解析失败后的重试）
                        .or()
                        .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.SERIAL_NUMBERED)
                        // 港口已解析、待客户信用余额查询
                        .or()
                        .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PORT_RESOLVED)
                        // 信用余额已回写、待 CRM 建单（含进程中断后的重入）
                        .or()
                        .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREDIT_RESOLVED)
                        // 建单认领超时（进程异常中断），允许重新进入建单
                        .or()
                        .nested(w -> w.eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREATING)
                                .lt(HeartPoDO::getLastSubmitAt, LocalDateTime.now()
                                        .minusMinutes(HeartOrderConstants.CREATE_CLAIM_TIMEOUT_MINUTES))))
                // 未被认领，或认领已超时（进程异常中断的兜底）
                .and(w -> w.isNull(HeartPoDO::getClaimToken)
                        .or().lt(HeartPoDO::getClaimAt, LocalDateTime.now()
                                .minusMinutes(HeartOrderConstants.CREATE_CLAIM_TIMEOUT_MINUTES)))
                .notIn(!excludeIds.isEmpty(), HeartPoDO::getId, excludeIds)
                .orderByAsc(HeartPoDO::getCreatedAt)
                .last("LIMIT 1"));
    }

    /**
     * 认领 PO（条件更新，依赖数据库行级原子性保证并发互斥）
     *
     * @param poId  PO 主键
     * @param token 认领令牌
     * @return 是否认领成功
     */
    private boolean claim(Long poId, String token) {
        LocalDateTime now = LocalDateTime.now();
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .and(w -> w.isNull(HeartPoDO::getClaimToken)
                        .or().lt(HeartPoDO::getClaimAt, now
                                .minusMinutes(HeartOrderConstants.CREATE_CLAIM_TIMEOUT_MINUTES)))
                .set(HeartPoDO::getClaimToken, token)
                .set(HeartPoDO::getClaimAt, now));
        return rows > 0;
    }

    /**
     * 释放认领
     *
     * <p>仅成功时释放；失败时保留认领，由认领超时实现退避重试，避免失败记录长期占用队列首位。</p>
     *
     * @param poId  PO 主键
     * @param token 认领令牌
     */
    private void releaseClaim(Long poId, String token) {
        heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .eq(HeartPoDO::getClaimToken, token)
                .set(HeartPoDO::getClaimToken, null)
                .set(HeartPoDO::getClaimAt, null));
    }

    /**
     * 处理单条 PO，异常隔离，不影响本轮其余记录
     *
     * @param po    待处理 PO
     * @param token 认领令牌
     * @return 单条处理结果
     */
    private HeartOrderItemSubmitResult processOne(HeartPoDO po, String token) {
        Long poId = po.getId();
        String poNo = po.getPoNo();
        String cacPoNo = null;
        boolean success = false;
        try {
            cacPoNo = acquireCacPoNo(po);
            // 港口未解析时执行附件上传与港口解析；已解析（含建单认领超时回到 CREATING）的 PO 直接进入后续步骤
            if (needResolvePorts(po)) {
                String portSkipReason = resolveAttachmentAndPorts(poId, poNo);
                if (portSkipReason != null) {
                    return new HeartOrderItemSubmitResult(poId, poNo,
                            HeartOrderConstants.SUBMIT_STATUS_FAILED, portSkipReason, cacPoNo, null);
                }
            }
            String bomSkipReason = resolveBomVersion(poId, poNo);
            if (bomSkipReason != null) {
                return new HeartOrderItemSubmitResult(poId, poNo,
                        HeartOrderConstants.SUBMIT_STATUS_FAILED, bomSkipReason, cacPoNo, null);
            }
            String creditSkipReason = resolveCredit(poId, poNo);
            if (creditSkipReason != null) {
                return new HeartOrderItemSubmitResult(poId, poNo,
                        HeartOrderConstants.SUBMIT_STATUS_FAILED, creditSkipReason, cacPoNo, null);
            }
            HeartOrderSubmitResult createResult = createContract(poId, poNo, cacPoNo);
            success = HeartOrderConstants.SUBMIT_STATUS_SUCCESS.equals(createResult.status());
            return new HeartOrderItemSubmitResult(poId, poNo, createResult.status(),
                    createResult.message(), cacPoNo, createResult.crmContractNo());
        } catch (Exception e) {
            log.error("【{}】单条处理异常, 继续处理下一条, poId={}, poNo={}",
                    HeartOrderLogConstants.LOG_BIZ, poId, poNo, e);
            String reason = "处理异常: " + e.getMessage();
            recordFailure(poId, token, reason);
            return new HeartOrderItemSubmitResult(poId, poNo,
                    HeartOrderConstants.SUBMIT_STATUS_FAILED, reason, cacPoNo, null);
        } finally {
            if (success) {
                releaseClaim(poId, token);
            } else {
                log.info("【{}】本轮未成功, 保留认领以便超时后重试, poId={}, poNo={}",
                        HeartOrderLogConstants.LOG_BIZ, poId, poNo);
            }
        }
    }

    /**
     * 获取 CAC PO 号，已有号时直接复用
     *
     * @param po PO 主表
     * @return CAC PO 号
     */
    private String acquireCacPoNo(HeartPoDO po) {
        String cacPoNo = po.getCacPoNo();
        if (!StringUtils.hasText(cacPoNo)) {
            cacPoNo = heartSerialNoService.acquireCacPoNo(po.getId());
            log.info("【{}】CAC PO 取号完成, poId={}, poNo={}, cacPoNo={}",
                    HeartOrderLogConstants.LOG_BIZ, po.getId(), po.getPoNo(), cacPoNo);
        }
        return cacPoNo;
    }

    /**
     * 判断是否需要执行附件上传与港口解析
     *
     * @param po PO 主表
     * @return 是否需要解析
     */
    private boolean needResolvePorts(HeartPoDO po) {
        return !HeartPoProcessStatusConstants.PORT_RESOLVED.equals(po.getProcessStatus())
                && !HeartPoProcessStatusConstants.CREDIT_RESOLVED.equals(po.getProcessStatus())
                && !HeartPoProcessStatusConstants.CREATING.equals(po.getProcessStatus());
    }

    /**
     * 上传附件并解析港口对象 ID
     *
     * <p>港口/目的地未匹配时不抛异常，原因已写入 PO 备注，由调用方跳过本轮建单等待重试。</p>
     *
     * @param poId PO 主键
     * @param poNo PO 单号
     * @return 跳过原因，解析成功返回 {@code null}
     */
    private String resolveAttachmentAndPorts(Long poId, String poNo) {
        // 附件上传并按需落盘 NAS，已有 URL 时跳过
        heartAttachmentService.resolveAndSaveAttachment(poId);
        log.info("【{}】PO 附件上传完成, poId={}, poNo={}", HeartOrderLogConstants.LOG_BIZ, poId, poNo);
        // 港口解析并回写对象 ID，三项齐全后推进 PORT_RESOLVED
        String skipReason = heartPortService.resolveAndSavePorts(poId);
        if (skipReason != null) {
            log.info("【{}】港口/目的地未匹配, 已记录备注等待重试, poId={}, poNo={}, reason={}",
                    HeartOrderLogConstants.LOG_BIZ, poId, poNo, skipReason);
            return skipReason;
        }
        log.info("【{}】港口对象ID回写完成, poId={}, poNo={}", HeartOrderLogConstants.LOG_BIZ, poId, poNo);
        return null;
    }

    /**
     * 解析 BOM 版本并回写明细
     *
     * <p>无法确定版本时不改变状态，仅追加备注，便于人工修正后自动重试。</p>
     *
     * @param poId PO 主键
     * @param poNo PO 单号
     * @return 跳过原因，解析成功返回 {@code null}
     */
    private String resolveBomVersion(Long poId, String poNo) {
        String bomSkipReason = heartBomVersionService.resolveAndSaveBomVersions(poId);
        if (bomSkipReason != null) {
            appendRemark(poId, bomSkipReason);
            log.info("【{}】BOM版本未确定, 跳过建单, poId={}, poNo={}, reason={}",
                    HeartOrderLogConstants.LOG_BIZ, poId, poNo, bomSkipReason);
            return bomSkipReason;
        }
        log.info("【{}】BOM版本解析完成, poId={}, poNo={}", HeartOrderLogConstants.LOG_BIZ, poId, poNo);
        return null;
    }

    /**
     * 查询并回写客户信用余额
     *
     * <p>建单前实时查询 NC，余额查询失败或无数据时抛出异常，
     * 由 {@link #processOne} 统一记录失败原因并阻断建单。</p>
     *
     * @param poId PO 主键
     * @param poNo PO 单号
     * @return 跳过原因，回写成功返回 {@code null}
     */
    private String resolveCredit(Long poId, String poNo) {
        String creditSkipReason = heartCreditService.resolveAndSaveCredit(poId);
        if (creditSkipReason != null) {
            log.info("【{}】客户信用余额未回写, 跳过建单, poId={}, poNo={}, reason={}",
                    HeartOrderLogConstants.LOG_BIZ, poId, poNo, creditSkipReason);
            return creditSkipReason;
        }
        log.info("【{}】客户信用余额回写完成, poId={}, poNo={}", HeartOrderLogConstants.LOG_BIZ, poId, poNo);
        return null;
    }

    /**
     * 调用 CRM 建单并封装单条结果
     *
     * @param poId    PO 主键
     * @param poNo    PO 单号
     * @param cacPoNo CAC PO 号
     * @return 单条提交结果
     */
    private HeartOrderSubmitResult createContract(Long poId, String poNo, String cacPoNo) {
        // 服务内部完成幂等校验、报文组装、提交记录落库与状态推进
        HeartOrderCreateResult createResult = heartOrderCreateService.createOrder(poId);
        if (!createResult.success()) {
            log.error("【{}】CRM 建单失败, poId={}, poNo={}, message={}",
                    HeartOrderLogConstants.LOG_BIZ, poId, poNo, createResult.message());
            return new HeartOrderSubmitResult(HeartOrderConstants.SUBMIT_STATUS_FAILED,
                    createResult.message(), cacPoNo, null);
        }
        log.info("【{}】CRM 建单完成, poId={}, poNo={}, crmContractNo={}, skipped={}",
                HeartOrderLogConstants.LOG_BIZ, poId, poNo, createResult.crmContractNo(), createResult.skipped());
        return new HeartOrderSubmitResult(HeartOrderConstants.SUBMIT_STATUS_SUCCESS,
                createResult.message(), cacPoNo, createResult.crmContractNo());
    }

    /**
     * 汇总本轮批量结果
     *
     * @param items        单条明细
     * @param successCount 成功条数
     * @param failedCount  失败条数
     * @param hasMore      是否仍有待处理 PO
     * @return 批量结果
     */
    private HeartOrderBatchSubmitResult buildBatchResult(List<HeartOrderItemSubmitResult> items,
                                                         int successCount, int failedCount, boolean hasMore) {
        if (items.isEmpty()) {
            log.info("【{}】无待处理 PO, 跳过", HeartOrderLogConstants.LOG_BIZ);
            return new HeartOrderBatchSubmitResult(HeartOrderConstants.SUBMIT_STATUS_NO_DATA,
                    "无待处理 PO", 0, 0, 0, false, List.of());
        }
        String status;
        if (failedCount == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_SUCCESS;
        } else if (successCount == 0) {
            status = HeartOrderConstants.SUBMIT_STATUS_FAILED;
        } else {
            status = HeartOrderConstants.SUBMIT_STATUS_PARTIAL;
        }
        String message = String.format("本轮处理%d条，成功%d条，失败%d条",
                items.size(), successCount, failedCount);
        log.info("【{}】{}, hasMore={}", HeartOrderLogConstants.LOG_BIZ, message, hasMore);
        return new HeartOrderBatchSubmitResult(status, message, items.size(),
                successCount, failedCount, hasMore, items);
    }

    /**
     * 追加主表备注，保留原有内容
     *
     * @param poId PO 主键
     * @param note 追加说明
     */
    private void appendRemark(Long poId, String note) {
        HeartPoDO latest = heartPoMapper.selectById(poId);
        String existing = latest == null ? null : latest.getRemark();
        if (StringUtils.hasText(existing) && existing.contains(note)) {
            return;
        }
        heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .set(HeartPoDO::getRemark, mergeRemark(existing, note))
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
    }

    /**
     * 记录失败原因并释放本轮认领
     *
     * <p>原因追加到备注，同时写入 {@code fail_reason}；当前处于 {@code CREATING} 时回退为
     * {@code PORT_RESOLVED}，并清空本次认领令牌，保证下一轮调度自动重新执行（含接口重查），
     * 无需人工修改状态。</p>
     *
     * @param poId   PO 主键
     * @param token  本轮认领令牌
     * @param reason 失败原因
     */
    private void recordFailure(Long poId, String token, String reason) {
        try {
            HeartPoDO latest = heartPoMapper.selectById(poId);
            if (latest == null) {
                return;
            }
            heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                    .eq(HeartPoDO::getId, poId)
                    .eq(HeartPoDO::getClaimToken, token)
                    .set(HeartPoDO::getClaimToken, null)
                    .set(HeartPoDO::getClaimAt, null)
                    .set(HeartPoDO::getFailReason, truncate(reason))
                    .set(HeartPoDO::getRemark, mergeRemark(latest.getRemark(), reason))
                    .set(HeartPoProcessStatusConstants.CREATING.equals(latest.getProcessStatus()),
                            HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PORT_RESOLVED)
                    .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        } catch (Exception e) {
            log.error("【{}】失败原因回写异常, poId={}, reason={}",
                    HeartOrderLogConstants.LOG_BIZ, poId, reason, e);
        }
    }

    /**
     * 合并备注：保留原有内容，已包含同一说明时不重复追加，超长按列宽截断
     *
     * @param remark   原备注
     * @param addition 追加说明
     * @return 合并后的备注
     */
    private String mergeRemark(String remark, String addition) {
        if (!StringUtils.hasText(addition)) {
            return remark;
        }
        String note = truncate(addition);
        if (!StringUtils.hasText(remark)) {
            return note;
        }
        if (remark.contains(note)) {
            return remark;
        }
        return truncate(remark + HeartPoParseConstants.WARNING_SEPARATOR + note);
    }

    /**
     * 按列宽截断文本
     *
     * @param text 原始文本
     * @return 截断后的文本
     */
    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() > REMARK_MAX_LENGTH ? text.substring(0, REMARK_MAX_LENGTH) : text;
    }

    /**
     * 待建订单子表信息
     *
     * @param docId   文档 docId
     * @param sheetId 子表 ID
     * @param fields  子表字段列表
     */
    private record PendingOrderSheet(String docId, String sheetId, List<WeComFieldInfo> fields) {
    }
}
