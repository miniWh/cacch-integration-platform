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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Heart 邮件 PO 解析服务实现
 *
 * <p>消费已入库的 {@code MAIL_RECEIVED} 邮件：下载 PDF 附件 → AI 解析 → 主表/明细表落库。
 * 单封邮件失败仅置 {@code FAILED} 交由既有重试机制处理，不影响同轮其余邮件。</p>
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

    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public HeartPoParseRoundResult parsePendingMails(int maxPerRound) {
        int limit = maxPerRound <= 0 ? HeartPoParseConstants.PARSE_MAX_PER_ROUND : maxPerRound;
        long cursor = loadParseCursor();
        List<HeartMailDO> mails = heartMailMapper.selectList(Wrappers.<HeartMailDO>lambdaQuery()
                .eq(HeartMailDO::getProcessStatus, HeartMailProcessStatusConstants.MAIL_RECEIVED)
                .isNotNull(HeartMailDO::getAttachFiles)
                .and(wrapper -> wrapper.gt(HeartMailDO::getId, cursor)
                        .or().gt(HeartMailDO::getRetryCount, 0))
                .orderByAsc(HeartMailDO::getId)
                .last("LIMIT " + limit));
        if (mails.isEmpty()) {
            log.info("【{}】无待解析邮件, 跳过, cursor={}", LOG_BIZ, cursor);
            return new HeartPoParseRoundResult(0, 0);
        }
        log.info("【{}】开始解析邮件, 待解析 {} 封, cursor={}", LOG_BIZ, mails.size(), cursor);
        int created = 0;
        List<HeartPoParseFailure> failures = new ArrayList<>();
        for (HeartMailDO mail : mails) {
            try {
                created += parseOne(mail);
            } catch (Exception e) {
                log.info("【{}】单封邮件解析终止, mailId={}, subject={}, reason={}",
                        LOG_BIZ, mail.getId(), truncate(mail.getSubject(), 200), e.getMessage());
                log.error("【{}】单封邮件解析失败, 继续下一封, mailId={}", LOG_BIZ, mail.getId(), e);
                markFailed(mail.getId(), e.getMessage());
                failures.add(new HeartPoParseFailure(mail.getId(), mail.getMailKey(),
                        mail.getSubject(), e.getMessage()));
            }
        }
        long lastId = mails.getLast().getId();
        if (lastId > cursor) {
            saveParseCursor(lastId);
        }
        HeartPoParseRoundResult result = new HeartPoParseRoundResult(mails.size(), created);
        failures.forEach(result::addFailure);
        log.info("【{}】邮件解析落库完成, 待解析 {} 封, 新增 PO {} 条, 失败 {} 封, cursor {} -> {}",
                LOG_BIZ, mails.size(), created, failures.size(), cursor, lastId);
        return result;
    }

    /**
     * 读取解析游标
     *
     * @return 最后处理成功的邮件 id，缺失或格式异常时返回 0
     */
    private long loadParseCursor() {
        String raw = stringRedisTemplate.opsForValue().get(HeartMailConstants.PARSE_CURSOR_REDIS_KEY);
        if (!StringUtils.hasText(raw)) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("【{}】解析游标格式异常, 从头开始, raw={}", LOG_BIZ, raw);
            return 0L;
        }
    }

    /**
     * 保存解析游标
     *
     * @param mailId 本轮最后处理的邮件 id
     */
    private void saveParseCursor(long mailId) {
        stringRedisTemplate.opsForValue().set(
                HeartMailConstants.PARSE_CURSOR_REDIS_KEY, String.valueOf(mailId));
        log.info("【{}】解析游标已更新, mailId={}", LOG_BIZ, mailId);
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
        po.setTotalLiters(sum(items, HeartPoItemInfo::getQuantity));
        po.setTotalAmount(poInfo.getTotalAmount() != null
                ? poInfo.getTotalAmount() : sum(items, HeartPoItemInfo::getAmount));
        po.setMailId(mail.getId());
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
            row.setProductName(item.getProductName());
            row.setSpec(item.getProductCode());
            HeartProductSpecEnum specEnum = HeartProductSpecEnum.of(item.getProductCode());
            row.setPdCode(specEnum == null ? null : specEnum.getPdCode());
            if (specEnum == null && StringUtils.hasText(item.getProductCode())) {
                log.info("【{}】规格未匹配到物料编码, poId={}, lineNo={}, spec={}",
                        LOG_BIZ, poId, row.getLineNo(), item.getProductCode());
            }
            row.setCartonCount(item.getCartons() == null ? null : BigDecimal.valueOf(item.getCartons()));
            row.setUnitsPerCarton(item.getUnitsPerCarton());
            row.setLiters(item.getQuantity());
            row.setUnitPrice(item.getUnitPrice());
            row.setAmount(item.getAmount());
            row.setVolume(item.getVolume());
            row.setRemark(item.getRemark());
            row.setDataSource(HeartPoParseConstants.DATA_SOURCE_AI);
            heartPoItemMapper.insert(row);
        }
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
     * 标记邮件解析失败，交由既有重试机制处理
     *
     * @param mailId       邮件主键
     * @param errorMessage 异常信息
     */
    private void markFailed(Long mailId, String errorMessage) {
        String reason = StringUtils.hasText(errorMessage) ? errorMessage : "未知异常";
        updateMailStatus(mailId, HeartMailProcessStatusConstants.FAILED, reason);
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
