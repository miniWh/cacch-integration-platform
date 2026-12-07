package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.constant.heart.HeartMailConstants;
import com.cacch.integration.common.constant.heart.HeartMailProcessStatusConstants;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.event.heart.HeartMailParseFailedEvent;
import com.cacch.integration.entity.heart.HeartMailDO;
import com.cacch.integration.integration.fileserver.client.FileServerUploadClient;
import com.cacch.integration.integration.heart.adapter.HeartPoParseAdapter;
import com.cacch.integration.integration.heart.client.dto.HeartPoInfo;
import com.cacch.integration.integration.heart.client.dto.HeartPoParseResult;
import com.cacch.integration.mapper.heart.HeartMailMapper;
import com.cacch.integration.service.heart.api.IHeartPoParseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Heart 邮件 PO 解析服务实现
 *
 * <p>消费已入库的待处理邮件：下载 PDF 附件 → AI 解析 → 返回结构化结果，不再落库 PO 主表/明细表。
 * 结果由上层直接写入在线表格，写表成功后由上层调用 {@link #markMailParsed(Long)}。
 * 单封邮件失败置 {@code PARSE_FAILED} 并累计重试次数，超过最大重试次数转人工复核，不影响同轮其余邮件。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartPoParseServiceImpl implements IHeartPoParseService {

    private static final String LOG_BIZ = HeartPoParseConstants.LOG_BIZ;

    private static final TypeReference<List<Map<String, Object>>> ATTACHMENTS_TYPE = new TypeReference<>() {
    };

    private final HeartMailMapper heartMailMapper;

    private final HeartPoParseAdapter heartPoParseAdapter;

    private final FileServerUploadClient fileServerUploadClient;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public List<HeartMailDO> listPendingParseMails(int maxPerRound) {
        int limit = maxPerRound <= 0 ? HeartPoParseConstants.PARSE_MAX_PER_ROUND : maxPerRound;
        List<HeartMailDO> mails = heartMailMapper.selectList(Wrappers.<HeartMailDO>lambdaQuery()
                .isNotNull(HeartMailDO::getAttachFiles)
                .and(wrapper -> wrapper
                        .eq(HeartMailDO::getProcessStatus, HeartMailProcessStatusConstants.MAIL_RECEIVED)
                        .or(nested -> nested
                                .eq(HeartMailDO::getProcessStatus, HeartMailProcessStatusConstants.PARSE_FAILED)
                                .lt(HeartMailDO::getRetryCount, HeartMailConstants.MAX_RETRY)))
                .orderByAsc(HeartMailDO::getId)
                .last("LIMIT " + limit));
        log.info("【{}】待解析邮件查询完成, 邮件数={}", LOG_BIZ, mails.size());
        return mails;
    }

    @Override
    public List<HeartPoInfo> parseMailForSheet(HeartMailDO mail, String roundId) {
        try {
            return parseMailPdfs(mail);
        } catch (Exception e) {
            log.info("【{}】单封邮件解析终止, mailId={}, subject={}, reason={}",
                    LOG_BIZ, mail.getId(), truncate(mail.getSubject(), 200), e.getMessage());
            log.error("【{}】单封邮件解析失败, 跳过该邮件, mailId={}", LOG_BIZ, mail.getId(), e);
            markParseFailed(mail, e.getMessage());
            applicationEventPublisher.publishEvent(new HeartMailParseFailedEvent(
                    roundId, mail.getMailKey(), mail.getSubject(), e.getMessage()));
            return List.of();
        }
    }

    @Override
    public void markMailParsed(Long mailId) {
        updateMailStatus(mailId, HeartMailProcessStatusConstants.PARSED, "");
        log.info("【{}】邮件已标记为已解析, mailId={}", LOG_BIZ, mailId);
    }

    /**
     * 解析单封邮件下的全部 PDF 附件，返回 AI 解析结果（不落库）
     *
     * @param mail 邮件数据
     * @return 解析成功的 PO 列表，无 PDF 附件时返回空列表
     */
    private List<HeartPoInfo> parseMailPdfs(HeartMailDO mail) {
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
            return List.of();
        }
        List<HeartPoInfo> poInfos = new ArrayList<>();
        for (Map<String, Object> pdfFile : pdfFiles) {
            String fileName = String.valueOf(pdfFile.get(HeartPoParseConstants.ATTACHMENT_NAME));
            Object path = pdfFile.get(HeartPoParseConstants.ATTACHMENT_PATH);
            String url = path == null ? null : String.valueOf(path);
            byte[] pdfBytes = fileServerUploadClient.readFile(url);
            HeartPoParseResult result = heartPoParseAdapter.parse(pdfBytes, fileName);
            HeartPoInfo poInfo = result == null ? null : result.getPoInfo();
            if (poInfo == null) {
                throw new IllegalStateException("AI 解析结果为空, 无法提取 PO 信息");
            }
            if (!result.isParseSuccess()) {
                log.info("【{}】AI 解析未完全成功, 按已解析内容写入, mailId={}, file={}, warnings={}",
                        LOG_BIZ, mail.getId(), fileName, summarizeWarnings(result));
            }
            if (!StringUtils.hasText(poInfo.getPoNo())) {
                log.info("【{}】PO 号未识别, 按已解析内容写入, mailId={}, file={}", LOG_BIZ, mail.getId(), fileName);
            }
            poInfos.add(poInfo);
            log.info("【{}】PO 解析完成, 待写入表格, mailId={}, poNo={}, file={}", LOG_BIZ, mail.getId(), poInfo.getPoNo(), fileName);
        }
        return poInfos;
    }

    /**
     * 转换附件元信息数组
     *
     * @param attachFiles 邮件附件原文
     * @return 附件元信息列表
     */
    private List<Map<String, Object>> convertAttachments(Object attachFiles) {
        switch (attachFiles) {
            case null -> {
                return List.of();
            }
            case List<?> list -> {
                List<Map<String, Object>> result = new ArrayList<>();
                for (Object item : list) {
                    if (item instanceof Map<?, ?> map) {
                        Map<String, Object> converted = new java.util.LinkedHashMap<>();
                        map.forEach((key, value) -> converted.put(String.valueOf(key), value));
                        result.add(converted);
                    }
                }
                return result;
            }
            case String text when StringUtils.hasText(text) -> {
                try {
                    return objectMapper.readValue(text, ATTACHMENTS_TYPE);
                } catch (Exception e) {
                    log.info("【{}】附件元信息解析失败, 按无附件处理, reason={}", LOG_BIZ, e.getMessage());
                    return List.of();
                }
            }
            default -> {
            }
        }
        return List.of();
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
