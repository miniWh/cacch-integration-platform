package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartMailConstants;
import com.cacch.integration.common.constant.heart.HeartMailProcessStatusConstants;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.dto.heart.HeartPoParseFailure;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import com.cacch.integration.common.enums.heart.HeartProductSpecEnum;
import com.cacch.integration.common.event.heart.HeartMailParseFailedEvent;
import com.cacch.integration.entity.heart.HeartMailDO;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.entity.heart.HeartPoItemDO;
import com.cacch.integration.integration.fileserver.client.FileServerUploadClient;
import com.cacch.integration.integration.heart.adapter.HeartPoParseAdapter;
import com.cacch.integration.integration.heart.client.dto.HeartPoInfo;
import com.cacch.integration.integration.heart.client.dto.HeartPoItemInfo;
import com.cacch.integration.integration.heart.client.dto.HeartPoParseResult;
import com.cacch.integration.mapper.heart.HeartMailMapper;
import com.cacch.integration.mapper.heart.HeartPoItemMapper;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.service.heart.api.IHeartPoParseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Heart 邮件 PO 解析服务实现
 *
 * <p>消费已入库的 {@code MAIL_RECEIVED} 与待重试的 {@code PARSE_FAILED} 邮件：下载 PDF 附件 → AI 解析 → 主表/明细表落库。
 * 单封邮件失败置 {@code PARSE_FAILED} 并累计重试次数，超过最大重试次数转 {@code MANUAL_REVIEW}，不影响同轮其余邮件。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartPoParseServiceImpl implements IHeartPoParseService {

    private static final String LOG_BIZ = HeartPoParseConstants.LOG_BIZ;

    /**
     * 邮件附件元信息数组：[{name, sha256, path, size}]
     */
    private static final TypeReference<List<Map<String, Object>>> ATTACHMENTS_TYPE = new TypeReference<>() {
    };

    private final HeartMailMapper heartMailMapper;

    private final HeartPoMapper heartPoMapper;

    private final HeartPoItemMapper heartPoItemMapper;

    private final HeartPoParseAdapter heartPoParseAdapter;

    private final FileServerUploadClient fileServerUploadClient;

    private final HeartProperties heartProperties;

    private final ObjectMapper objectMapper;

    private final TransactionTemplate transactionTemplate;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public HeartPoParseRoundResult parsePendingMails(int maxPerRound, String roundId) {
        int limit = maxPerRound <= 0 ? HeartPoParseConstants.PARSE_MAX_PER_ROUND : maxPerRound;
        List<HeartMailDO> mails = heartMailMapper.selectList(Wrappers.<HeartMailDO>lambdaQuery()
                .isNotNull(HeartMailDO::getAttachFiles)
                .and(wrapper -> wrapper.eq(HeartMailDO::getProcessStatus, HeartMailProcessStatusConstants.MAIL_RECEIVED)
                        .or(nested -> nested
                                .eq(HeartMailDO::getProcessStatus, HeartMailProcessStatusConstants.PARSE_FAILED)
                                .lt(HeartMailDO::getRetryCount, HeartMailConstants.MAX_RETRY)))
                .orderByAsc(HeartMailDO::getId)
                .last("LIMIT " + limit));
        if (mails.isEmpty()) {
            log.info("【{}】无待解析邮件, 跳过", LOG_BIZ);
            return new HeartPoParseRoundResult(0, 0);
        }
        log.info("【{}】开始解析邮件, 待解析 {} 封", LOG_BIZ, mails.size());
        int created = 0;
        List<HeartPoParseFailure> failures = new ArrayList<>();
        for (HeartMailDO mail : mails) {
            try {
                created += parseOne(mail);
            } catch (Exception e) {
                log.info("【{}】单封邮件解析终止, mailId={}, subject={}, reason={}",
                        LOG_BIZ, mail.getId(), truncate(mail.getSubject(), 200), e.getMessage());
                log.error("【{}】单封邮件解析失败, 继续下一封, mailId={}", LOG_BIZ, mail.getId(), e);
                markParseFailed(mail, e.getMessage());
                HeartPoParseFailure failure = new HeartPoParseFailure(mail.getId(), mail.getMailKey(),
                        mail.getSubject(), e.getMessage());
                failures.add(failure);
                applicationEventPublisher.publishEvent(new HeartMailParseFailedEvent(
                        roundId, failure.mailKey(), failure.subject(), failure.reason()));
            }
        }
        HeartPoParseRoundResult result = new HeartPoParseRoundResult(mails.size(), created);
        failures.forEach(result::addFailure);
        log.info("【{}】邮件解析落库完成, 待解析 {} 封, 新增 PO {} 条, 失败 {} 封",
                LOG_BIZ, mails.size(), created, failures.size());
        return result;
    }

    /**
     * 解析本地固定路径样本 PDF 并落库，供临时测试接口使用
     *
     * <p>与邮件解析链路共用 AI 解析与落库逻辑，差异在于：按 PO 号命中时覆盖主表字段与明细，
     * 不推进处理状态；明细按行号原地覆盖，多余行物理删除。</p>
     *
     * @param filePath 本地 PDF 绝对路径
     * @return 落库后的 PO 主键
     */
    @Override
    public Long parseLocalPdf(String filePath) {
        Path path = Paths.get(filePath);
        byte[] pdfBytes;
        try {
            pdfBytes = Files.readAllBytes(path);
        } catch (IOException e) {
            throw new IllegalStateException("读取本地 PDF 失败: " + filePath, e);
        }
        String fileName = path.getFileName().toString();
        log.info("【{}】开始解析本地样本 PDF, file={}, size={} bytes", LOG_BIZ, filePath, pdfBytes.length);
        HeartPoParseResult result = heartPoParseAdapter.parse(pdfBytes, fileName);
        HeartPoInfo poInfo = result.getPoInfo();
        if (!result.isParseSuccess() || poInfo == null || !StringUtils.hasText(poInfo.getPoNo())) {
            throw new IllegalStateException("PO 号未识别: " + summarizeWarnings(result));
        }
        String poNo = poInfo.getPoNo().trim();
        return transactionTemplate.execute(status -> {
            HeartPoDO existing = heartPoMapper.selectOne(Wrappers.<HeartPoDO>lambdaQuery()
                    .eq(HeartPoDO::getPoNo, poNo));
            Long poId;
            if (existing == null) {
                HeartPoDO po = buildPo(null, poInfo, result, null, poNo);
                heartPoMapper.insert(po);
                poId = po.getId();
                log.info("【{}】本地样本新增 PO, poNo={}, poId={}", LOG_BIZ, poNo, poId);
            } else {
                poId = existing.getId();
                // 覆盖主表 AI 字段，保留处理状态、取号、认领等流程字段
                HeartPoDO parsed = buildPo(null, poInfo, result, null, poNo);
                parsed.setId(existing.getId());
                parsed.setProcessStatus(existing.getProcessStatus());
                parsed.setMailId(existing.getMailId());
                parsed.setAttachmentUrl(existing.getAttachmentUrl());
                parsed.setSubmitCount(existing.getSubmitCount());
                parsed.setRetryCount(existing.getRetryCount());
                heartPoMapper.updateById(parsed);
                log.info("【{}】本地样本覆盖 PO, poNo={}, poId={}, processStatus={}",
                        LOG_BIZ, poNo, poId, existing.getProcessStatus());
            }
            overwriteItems(poId, poInfo.getItems());
            return poId;
        });
    }

    /**
     * 覆盖 PO 明细：按行号原地更新，新增缺失行，多余行物理删除
     *
     * @param poId  PO 主键
     * @param items 解析明细
     */
    private void overwriteItems(Long poId, List<HeartPoItemInfo> items) {
        List<HeartPoItemDO> existingRows = heartPoItemMapper.selectList(Wrappers.<HeartPoItemDO>lambdaQuery()
                .eq(HeartPoItemDO::getPoId, poId));
        Map<Integer, HeartPoItemDO> byLineNo = new HashMap<>();
        for (HeartPoItemDO row : existingRows) {
            byLineNo.put(row.getLineNo(), row);
        }
        List<HeartPoItemInfo> source = items == null ? List.of() : items;
        Set<Long> keepIds = new HashSet<>();
        int index = 0;
        for (HeartPoItemInfo item : source) {
            index++;
            Integer lineNo = item.getLineNo() != null ? item.getLineNo() : index;
            HeartPoItemDO row = byLineNo.get(lineNo);
            if (row == null) {
                row = new HeartPoItemDO();
                row.setPoId(poId);
                row.setLineNo(lineNo);
                applyItem(row, item);
                heartPoItemMapper.insert(row);
            } else {
                applyItem(row, item);
                heartPoItemMapper.updateById(row);
                keepIds.add(row.getId());
            }
        }
        List<Long> extraIds = existingRows.stream()
                .map(HeartPoItemDO::getId)
                .filter(id -> !keepIds.contains(id))
                .toList();
        if (!extraIds.isEmpty()) {
            heartPoItemMapper.physicalDeleteByIds(extraIds);
            log.info("【{}】本地样本覆盖明细, 物理删除多余行, poId={}, lineIds={}", LOG_BIZ, poId, extraIds);
        }
    }

    /**
     * 解析单封邮件下的全部 PDF 附件
     *
     * @param mail 邮件数据
     * @return 该邮件新增 PO 条数
     */
    private int parseOne(HeartMailDO mail) {
        List<Map<String, Object>> attachments = convertAttachments(mail.getAttachFiles());
        List<Map<String, Object>> pdfFiles = attachments.stream()
                .filter(file -> {
                    Object name = file.get(HeartPoParseConstants.ATTACHMENT_NAME);
                    return name instanceof String fileName
                            && fileName.toLowerCase(Locale.ROOT)
                            .endsWith(HeartPoParseConstants.PDF_EXTENSION);
                })
                .toList();
        if (pdfFiles.isEmpty()) {
            log.info("【{}】邮件无 PDF 附件, 置 SKIP, mailId={}, subject={}",
                    LOG_BIZ, mail.getId(), truncate(mail.getSubject(), 200));
            updateMailStatus(mail.getId(), HeartMailProcessStatusConstants.SKIP,
                    HeartPoParseConstants.NO_PDF_REASON);
            return 0;
        }
        int created = 0;
        for (Map<String, Object> pdfFile : pdfFiles) {
            created += parsePdf(mail, pdfFile);
        }
        updateMailStatus(mail.getId(), HeartMailProcessStatusConstants.PARSED, "");
        return created;
    }

    /**
     * 解析单个 PDF 附件并落库 PO
     *
     * @param mail    邮件数据
     * @param pdfFile PDF 附件元信息
     * @return 新增 PO 条数（重复 PO 跳过时为 0）
     */
    private int parsePdf(HeartMailDO mail, Map<String, Object> pdfFile) {
        String fileName = String.valueOf(pdfFile.get(HeartPoParseConstants.ATTACHMENT_NAME));
        Object path = pdfFile.get(HeartPoParseConstants.ATTACHMENT_PATH);
        String url = path == null ? null : String.valueOf(path);
        byte[] pdfBytes = fileServerUploadClient.readFile(url);
        HeartPoParseResult result = heartPoParseAdapter.parse(pdfBytes, fileName);
        HeartPoInfo poInfo = result.getPoInfo();
        if (!result.isParseSuccess() || poInfo == null || !StringUtils.hasText(poInfo.getPoNo())) {
            throw new IllegalStateException("PO 号未识别: " + summarizeWarnings(result));
        }
        String poNo = poInfo.getPoNo().trim();
        Long existing = heartPoMapper.selectCount(Wrappers.<HeartPoDO>lambdaQuery()
                .eq(HeartPoDO::getPoNo, poNo));
        if (existing != null && existing > 0) {
            log.info("【{}】PO 已存在, 跳过该 PDF, mailId={}, poNo={}, file={}",
                    LOG_BIZ, mail.getId(), poNo, fileName);
            return 0;
        }
        transactionTemplate.executeWithoutResult(status -> {
            HeartPoDO po = buildPo(mail, poInfo, result, url, poNo);
            heartPoMapper.insert(po);
            insertItems(po.getId(), poInfo.getItems());
        });
        log.info("【{}】PO 解析落库完成, 待规则校验, mailId={}, poNo={}, file={}",
                LOG_BIZ, mail.getId(), poNo, fileName);
        return 1;
    }

    /**
     * 转换附件元信息数组
     *
     * @param attachFiles JSONB 存储的附件元信息
     * @return 附件元信息列表，无法识别时返回空列表
     */
    private List<Map<String, Object>> convertAttachments(Object attachFiles) {
        if (attachFiles == null) {
            return List.of();
        }
        List<Map<String, Object>> attachments = objectMapper.convertValue(attachFiles, ATTACHMENTS_TYPE);
        return attachments == null ? List.of() : attachments;
    }

    /**
     * 组装 PO 主表记录
     *
     * @param mail          邮件数据
     * @param poInfo        解析主体
     * @param result        解析结果
     * @param attachmentUrl 该 PDF 的可访问 URL
     * @param poNo          PO 号
     * @return PO 主表 DO
     */
    private HeartPoDO buildPo(HeartMailDO mail, HeartPoInfo poInfo, HeartPoParseResult result,
                              String attachmentUrl, String poNo) {
        List<HeartPoItemInfo> items = poInfo.getItems() == null ? List.of() : poInfo.getItems();
        HeartPoDO po = new HeartPoDO();
        po.setPoNo(poNo);
        po.setCustomerCode(heartProperties.getCrm().getCustomerCode());
        po.setCustomerName(poInfo.getCustomerName());
        po.setTradeTerm(poInfo.getTradeTerms());
        po.setPortOfLoading(poInfo.getPortOfLoading());
        String destinationName = trimToNull(poInfo.getDestination());
        String destinationCountry = trimToNull(poInfo.getDestinationCountry());
        String portOfDischarge = trimToNull(poInfo.getPortOfDischarge());
        // 兜底：AI 仍把「城市, 国家」写进港口或目的地时按逗号拆分，目的港保持为空
        String combined = portOfDischarge != null ? portOfDischarge : destinationName;
        if (combined != null && combined.contains(",")) {
            String[] parts = combined.split(",", 2);
            if (destinationName == null) {
                destinationName = trimToNull(parts[0]);
            }
            if (destinationCountry == null) {
                destinationCountry = trimToNull(parts[1]);
            }
            portOfDischarge = null;
        }
        po.setPortOfDischarge(portOfDischarge);
        po.setDestinationName(destinationName);
        po.setDestinationCountry(destinationCountry);
        po.setShippingLine(poInfo.getShippingLine());
        po.setContainerType(poInfo.getContainerType());
        po.setPackingType(poInfo.getPackingType());
        po.setCurrency(poInfo.getCurrency());
        po.setEtd(parseEtd(poInfo.getEtd()));
        po.setTotalCartons(sum(items, item -> item.getCartons() == null
                ? null : BigDecimal.valueOf(item.getCartons())));
        po.setTotalLiters(scale(sum(items, HeartPoItemInfo::getQuantity), 0));
        po.setTotalAmount(scale(poInfo.getTotalAmount() != null
                ? poInfo.getTotalAmount() : sum(items, HeartPoItemInfo::getAmount), 2));
        po.setMailId(mail == null ? null : mail.getId());
        po.setAttachmentUrl(attachmentUrl);
        po.setParseConfidence(result.getConfidence());
        if (StringUtils.hasText(result.getRawJson())) {
            po.setParsePayload(objectMapper.readTree(result.getRawJson()));
        }
        po.setProcessStatus(HeartPoProcessStatusConstants.PARSED);
        po.setRemark(buildRemark(poInfo.getRemark(), result.getWarnings()));
        po.setSubmitCount(0);
        po.setRetryCount(0);
        return po;
    }

    /**
     * 写入 PO 明细行
     *
     * @param poId  PO 主键
     * @param items 解析明细
     */
    private void insertItems(Long poId, List<HeartPoItemInfo> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        int index = 0;
        for (HeartPoItemInfo item : items) {
            index++;
            HeartPoItemDO row = new HeartPoItemDO();
            row.setPoId(poId);
            row.setLineNo(item.getLineNo() != null ? item.getLineNo() : index);
            applyItem(row, item);
            heartPoItemMapper.insert(row);
        }
    }

    /**
     * 将解析明细写入 DO，供新增与覆盖共用
     *
     * @param row  明细 DO
     * @param item 解析明细
     */
    private void applyItem(HeartPoItemDO row, HeartPoItemInfo item) {
        row.setProductName(item.getProductName());
        row.setSpec(item.getProductCode());
        HeartProductSpecEnum specEnum = HeartProductSpecEnum.of(item.getProductName());
        row.setPdCode(specEnum == null ? null : specEnum.getPdCode());
        if (specEnum == null && StringUtils.hasText(item.getProductName())) {
            log.info("【{}】产品规格未匹配到物料编码, poId={}, lineNo={}, spec={}",
                    LOG_BIZ, row.getPoId(), row.getLineNo(), item.getProductName());
        }
        row.setCartonCount(item.getCartons() == null ? null : BigDecimal.valueOf(item.getCartons()));
        row.setUnitsPerCarton(scale(item.getUnitsPerCarton(), 2));
        row.setLiters(scale(item.getQuantity(), 0));
        row.setUnitPrice(scale(item.getUnitPrice(), 2));
        row.setAmount(scale(item.getAmount(), 2));
        row.setVolume(item.getVolume());
        row.setRemark(item.getRemark());
        row.setDataSource(HeartPoParseConstants.DATA_SOURCE_AI);
    }

    /**
     * 按指定小数位四舍五入，空值保持为空
     *
     * @param value 原值
     * @param scale 小数位数
     * @return 舍入后的值
     */
    private static BigDecimal scale(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
    }

    /**
     * 按取值函数汇总明细数值，空值忽略，全部为空时返回 null
     *
     * @param items  明细列表
     * @param getter 取值函数
     * @return 汇总值
     */
    private BigDecimal sum(List<HeartPoItemInfo> items, Function<HeartPoItemInfo, BigDecimal> getter) {
        BigDecimal total = null;
        for (HeartPoItemInfo item : items) {
            BigDecimal value = getter.apply(item);
            if (value == null) {
                continue;
            }
            total = total == null ? value : total.add(value);
        }
        return total;
    }

    /**
     * 按配置格式依次解析 ETD 原文日期
     *
     * @param etd ETD 原文
     * @return 日期，全部格式解析失败时返回 null
     */
    private LocalDate parseEtd(String etd) {
        if (!StringUtils.hasText(etd)) {
            return null;
        }
        String value = etd.trim();
        for (String pattern : HeartPoParseConstants.DATE_PATTERNS) {
            try {
                return LocalDate.parse(value, DateTimeFormatter.ofPattern(pattern));
            } catch (DateTimeParseException ignored) {
                // 依次尝试下一个格式
            }
        }
        log.info("【{}】ETD 日期无法识别, etd={}", LOG_BIZ, value);
        return null;
    }

    /**
     * 去除首尾空白，空串返回 null
     *
     * @param value 原文
     * @return 去空白后的值
     */
    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 组装主表备注：原文备注 + 解析告警摘要，超长截断
     *
     * @param remark   原文备注
     * @param warnings 解析告警
     * @return 备注内容
     */
    private String buildRemark(String remark, List<String> warnings) {
        StringBuilder builder = new StringBuilder(StringUtils.hasText(remark) ? remark.trim() : "");
        if (warnings != null && !warnings.isEmpty()) {
            if (!builder.isEmpty()) {
                builder.append(HeartPoParseConstants.WARNING_SEPARATOR);
            }
            builder.append(HeartPoParseConstants.REMARK_WARNING_PREFIX)
                    .append(String.join(HeartPoParseConstants.WARNING_SEPARATOR, warnings));
        }
        return truncate(builder.toString(), HeartPoParseConstants.REMARK_MAX_LENGTH);
    }

    /**
     * 汇总解析告警摘要，用于 PO 号未识别时的异常信息
     *
     * @param result 解析结果
     * @return 告警摘要
     */
    private String summarizeWarnings(HeartPoParseResult result) {
        if (result == null) {
            return "解析结果为空";
        }
        List<String> warnings = result.getWarnings();
        if (warnings == null || warnings.isEmpty()) {
            return "无告警信息";
        }
        return String.join(HeartPoParseConstants.WARNING_SEPARATOR, warnings);
    }

    /**
     * 更新邮件流程状态与失败原因
     *
     * @param mailId     邮件主键
     * @param status     目标状态
     * @param failReason 失败原因
     */
    private void updateMailStatus(Long mailId, String status, String failReason) {
        heartMailMapper.update(null, Wrappers.<HeartMailDO>lambdaUpdate()
                .eq(HeartMailDO::getId, mailId)
                .set(HeartMailDO::getProcessStatus, status)
                .set(HeartMailDO::getFailReason,
                        truncate(failReason, HeartPoParseConstants.REMARK_MAX_LENGTH))
                .set(HeartMailDO::getUpdatedAt, LocalDateTime.now()));
    }

    /**
     * 标记邮件解析失败并累计重试次数，超过最大重试次数转人工复核
     *
     * @param mail         邮件数据
     * @param errorMessage 异常信息
     */
    private void markParseFailed(HeartMailDO mail, String errorMessage) {
        String reason = StringUtils.hasText(errorMessage) ? errorMessage : "未知异常";
        int retryCount = (mail.getRetryCount() == null ? 0 : mail.getRetryCount()) + 1;
        boolean exceeded = retryCount >= HeartMailConstants.MAX_RETRY;
        String status = exceeded ? HeartMailProcessStatusConstants.MANUAL_REVIEW
                : HeartMailProcessStatusConstants.PARSE_FAILED;
        heartMailMapper.update(null, Wrappers.<HeartMailDO>lambdaUpdate()
                .eq(HeartMailDO::getId, mail.getId())
                .set(HeartMailDO::getProcessStatus, status)
                .set(HeartMailDO::getRetryCount, retryCount)
                .set(HeartMailDO::getFailReason,
                        truncate(reason, HeartPoParseConstants.REMARK_MAX_LENGTH))
                .set(HeartMailDO::getUpdatedAt, LocalDateTime.now()));
        if (exceeded) {
            log.info("【{}】邮件解析重试超限, 转人工复核, mailId={}, retryCount={}",
                    LOG_BIZ, mail.getId(), retryCount);
        }
    }

    /**
     * 截断文本
     *
     * @param value     原文
     * @param maxLength 最大长度
     * @return 截断后的文本
     */
    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
