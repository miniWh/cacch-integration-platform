package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartMailConstants;
import com.cacch.integration.common.constant.heart.HeartMailLogConstants;
import com.cacch.integration.common.constant.heart.HeartMailProcessStatusConstants;
import com.cacch.integration.common.dto.batch.BatchProcessDetail;
import com.cacch.integration.common.dto.batch.BatchProcessStatus;
import com.cacch.integration.common.dto.heart.HeartMailPullItem;
import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.event.heart.HeartMailSaveFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartMailDO;
import com.cacch.integration.integration.fileserver.client.FileServerUploadClient;
import com.cacch.integration.integration.heart.client.HeartMailClient;
import com.cacch.integration.integration.heart.client.dto.HeartMailAttachmentInfo;
import com.cacch.integration.integration.heart.client.dto.HeartMailBatch;
import com.cacch.integration.integration.heart.client.dto.HeartMailInfo;
import com.cacch.integration.mapper.heart.HeartMailMapper;
import com.cacch.integration.service.common.redis.RedisCursorStore;
import com.cacch.integration.service.common.redis.RedisDistributedLock;
import com.cacch.integration.service.heart.api.IHeartMailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Heart 邮件拉取与入库服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartMailServiceImpl implements IHeartMailService {

    private static final String LOG_BIZ = HeartMailLogConstants.LOG_BIZ;

    /**
     * 本次邮件新增入库
     */
    private static final int SAVE_INSERTED = 1;

    /**
     * 失败邮件重试成功（更新）
     */
    private static final int SAVE_UPDATED = 2;

    /**
     * 已存在或无法去重，跳过
     */
    private static final int SAVE_SKIPPED = 0;

    /**
     * 入库失败（已落失败状态）
     */
    private static final int SAVE_FAILED = -1;

    private final HeartMailClient heartMailClient;

    private final HeartMailMapper heartMailMapper;

    private final FileServerUploadClient fileServerUploadClient;

    private final HeartProperties heartProperties;

    private final RedisDistributedLock redisDistributedLock;

    private final RedisCursorStore redisCursorStore;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public List<HeartMailInfo> queryMails(LocalDateTime startTime, LocalDateTime endTime) {
        LocalDateTime queryStart = resolveStart(startTime);
        LocalDateTime queryEnd = resolveEnd(endTime);
        validateRange(queryStart, queryEnd);
        log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                "开始拉取邮件, startTime=" + queryStart + ", endTime=" + queryEnd));
        try {
            List<HeartMailInfo> mails = heartMailClient.queryMails(queryStart, queryEnd);
            log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction("拉取邮件完成, 共 " + mails.size() + " 封"));
            return mails;
        } catch (BizException e) {
            log.error("【{}】拉取邮件失败, startTime={}, endTime={}, error={}",
                    LOG_BIZ, queryStart, queryEnd, e.getMessage());
            throw e;
        }
    }

    @Override
    public long forceReleasePullLock() {
        String lockKey = HeartMailConstants.PULL_LOCK_REDIS_KEY;
        long remainMillis = redisDistributedLock.remainTtlMillis(lockKey);
        boolean removed = redisDistributedLock.forceUnlock(lockKey);
        log.warn("【{}】{}, 释放前剩余={}ms, 是否删除={}", LOG_BIZ, HeartMailLogConstants.buildAction("强制释放邮件拉取锁, lockKey=" + lockKey), remainMillis, removed);
        return remainMillis;
    }

    @Override
    public HeartMailPullResult pullAndSaveMails(LocalDateTime startTime, LocalDateTime endTime, String roundId) {
        HeartMailPullResult result = new HeartMailPullResult();
        String lockToken = UUID.randomUUID().toString();
        if (!redisDistributedLock.tryLock(HeartMailConstants.PULL_LOCK_REDIS_KEY, lockToken, Duration.ofSeconds(HeartMailConstants.PULL_LOCK_TTL_SECONDS))) {
            long remainMillis = redisDistributedLock.remainTtlMillis(HeartMailConstants.PULL_LOCK_REDIS_KEY);
            result.setSkipReason("拉取锁被其他任务占用");
            result.setLockRemainMillis(remainMillis);
            log.warn("【{}】{}, lockKey={}, 剩余={}ms", LOG_BIZ, HeartMailLogConstants.buildAction(
                    "拉取任务已被其他实例占用, 本轮跳过"), HeartMailConstants.PULL_LOCK_REDIS_KEY, remainMillis);
            return result;
        }
        long begin = System.currentTimeMillis();
        try {
            retryFailedMails(result);
            boolean manualMode = startTime != null;
            LocalDateTime queryStart = resolveWindowStart(startTime);
            LocalDateTime queryEnd = resolveEnd(endTime);
            validateRange(queryStart, queryEnd);
            log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                    "开始拉取并入库邮件, 模式=" + (manualMode ? "手动时间区间(不读游标)" : "增量游标")
                            + ", startTime=" + queryStart + ", endTime=" + queryEnd));
            int batchSize = resolveMaxPerBatch();
            Long sinceUid = manualMode ? null : redisCursorStore.readWindowUid(
                    HeartMailConstants.PULL_UID_CURSOR_REDIS_KEY, toEpochMillis(queryStart));
            int batchCount = 0;
            while (true) {
                HeartMailBatch batch;
                try {
                    batch = heartMailClient.fetchMailBatch(queryStart, queryEnd, sinceUid, batchSize);
                } catch (BizException e) {
                    log.warn("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                            "邮件拉取提前结束, 已完成批次=" + batchCount + ", 已入库=" + result.getPulled()
                                    + " 封, 原因=" + e.getMessage()));
                    throw e;
                }
                batchCount++;
                List<HeartMailInfo> mails = batch.mails();
                if (mails.isEmpty()) {
                    log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                            "第 " + batchCount + " 批无邮件, 结束续拉"));
                    break;
                }
                result.setPulled(result.getPulled() + mails.size());
                for (HeartMailInfo mail : mails) {
                    saveOneMail(result, mail);
                }
                long previousUid = sinceUid == null ? 0L : sinceUid;
                if (!manualMode) {
                    redisCursorStore.writeWindowUid(HeartMailConstants.PULL_UID_CURSOR_REDIS_KEY,
                            toEpochMillis(queryStart), batch.maxUid(),
                            Duration.ofSeconds(HeartMailConstants.PULL_UID_CURSOR_TTL_SECONDS));
                }
                redisDistributedLock.renew(HeartMailConstants.PULL_LOCK_REDIS_KEY, lockToken,
                        Duration.ofSeconds(HeartMailConstants.PULL_LOCK_TTL_SECONDS));
                log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                        "第 " + batchCount + " 批入库完成, 本批=" + mails.size()
                                + " 封, maxUid=" + batch.maxUid() + ", 是否还有剩余=" + batch.hasMore()));
                if (mails.size() >= batchSize && batch.hasMore()) {
                    log.warn("【{}】本批取满 {} 封且仍有剩余, 疑似邮件积压, 建议评估单批大小与调度周期",
                            LOG_BIZ, batchSize);
                }
                sinceUid = batch.maxUid();
                if (!batch.hasMore()) {
                    break;
                }
                if (batch.maxUid() <= previousUid) {
                    log.warn("【{}】UID 未前进, 终止续拉防止死循环, sinceUid={}", LOG_BIZ, previousUid);
                    result.recordFailure(new HeartMailPullItem("PULL_TASK", "邮件拉取"),
                            "UID 未前进, 终止续拉");
                    break;
                }
            }
            if (!manualMode) {
                advancePullCursor(queryEnd);
            }
            result.setBatchCount(batchCount);
            result.setElapsedMs(System.currentTimeMillis() - begin);
            logRoundSummary(result);
            publishSaveFailedEvents(result, roundId);
            return result;
        } finally {
            releasePullLock(lockToken);
        }
    }

    /**
     * 保存单封邮件并记录结果
     *
     * <p>入库异常时补写 {@code FAILED} 行，保证后续重试任务可捞到该邮件。</p>
     *
     * @param result 执行结果
     * @param mail   邮件信息
     */
    private void saveOneMail(HeartMailPullResult result, HeartMailInfo mail) {
        HeartMailPullItem item = new HeartMailPullItem(resolveMailKey(mail), mail.getSubject());
        try {
            recordSaveResult(result, item, saveMail(mail));
        } catch (Exception e) {
            String reason = "邮件入库异常: " + e.getMessage();
            saveFailedRowOnException(mail, item.mailKey(), reason);
            deleteTempFiles(mail);
            result.recordFailure(item, reason);
            log.error("【{}】邮件入库异常, mailKey={}, messageId={}, uid={}, error={}",
                    LOG_BIZ, item.mailKey(), mail.getMessageId(), mail.getUid(), e.getMessage());
        }
    }

    /**
     * 入库异常时补写失败行（按去重键幂等）
     *
     * @param mail    邮件信息
     * @param mailKey 去重键
     * @param reason  失败原因
     */
    private void saveFailedRowOnException(HeartMailInfo mail, String mailKey, String reason) {
        try {
            HeartMailDO existing = heartMailMapper.selectOne(Wrappers.<HeartMailDO>lambdaQuery()
                    .eq(HeartMailDO::getMailKey, mailKey));
            HeartMailDO row = buildRow(mail, mailKey);
            failRow(row, reason, existing);
            if (existing == null) {
                heartMailMapper.insert(row);
            } else {
                row.setId(existing.getId());
                heartMailMapper.updateById(row);
            }
        } catch (Exception e) {
            log.error("【{}】失败行补写失败, mailKey={}, error={}", LOG_BIZ, mailKey, e.getMessage());
        }
    }

    /**
     * 输出本轮汇总与失败明细日志
     *
     * @param result 执行结果
     */
    private void logRoundSummary(HeartMailPullResult result) {
        log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                "邮件入库完成, 拉取=" + result.getPulled() + " 封, 批次数=" + result.getBatchCount()
                        + ", 重试=" + result.getRetried() + " 封, 成功=" + result.getSuccessCount()
                        + " 封, 跳过=" + result.getSkipCount() + " 封, 失败=" + result.getFailureCount()
                        + " 封, 耗时=" + result.getElapsedMs() + "ms"));
        for (BatchProcessDetail<HeartMailPullItem> detail : result.getDetails()) {
            if (detail.getStatus() != BatchProcessStatus.FAILURE) {
                continue;
            }
            HeartMailPullItem item = detail.getItem();
            log.warn("【{}】失败明细, mailKey={}, subject={}, reason={}",
                    LOG_BIZ, item.mailKey(), item.subject(), detail.getReason());
        }
    }

    /**
     * 释放拉取锁（仅持有者可释放）
     *
     * @param token 实例令牌
     */
    private void releasePullLock(String token) {
        try {
            redisDistributedLock.unlock(HeartMailConstants.PULL_LOCK_REDIS_KEY, token);
        } catch (Exception e) {
            log.warn("【{}】释放拉取锁失败, error={}", LOG_BIZ, e.getMessage());
        }
    }

    /**
     * 发布邮件入库失败事件
     *
     * @param result  本轮拉取结果
     * @param roundId 本轮标识
     */
    private void publishSaveFailedEvents(HeartMailPullResult result, String roundId) {
        for (BatchProcessDetail<HeartMailPullItem> detail : result.getDetails()) {
            if (detail.getStatus() != BatchProcessStatus.FAILURE) {
                continue;
            }
            HeartMailPullItem item = detail.getItem();
            applicationEventPublisher.publishEvent(new HeartMailSaveFailedEvent(
                    roundId, item.mailKey(), item.subject(), detail.getReason()));
        }
    }

    /**
     * 计算拉取窗口起点
     *
     * <p>调用方显式传入开始时间时直接采用；否则从 Redis 时间游标回退重叠分钟数续拉，
     * 游标缺失时从当天 00:00 开始。</p>
     *
     * @param startTime 调用方开始时间，可为空
     * @return 实际开始时间
     */
    private LocalDateTime resolveWindowStart(LocalDateTime startTime) {
        if (startTime != null) {
            return startTime;
        }
        Long cursorMillis = redisCursorStore.readTimeCursor(HeartMailConstants.PULL_CURSOR_REDIS_KEY);
        if (cursorMillis == null) {
            return LocalDate.now().atStartOfDay();
        }
        LocalDateTime cursor = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(cursorMillis), ZoneId.systemDefault());
        return cursor.minusMinutes(HeartMailConstants.PULL_OVERLAP_MINUTES);
    }

    /**
     * 推进时间游标到本轮结束时间
     *
     * @param queryEnd 本轮结束时间
     */
    private void advancePullCursor(LocalDateTime queryEnd) {
        long endMillis = toEpochMillis(queryEnd);
        Long current = redisCursorStore.readTimeCursor(HeartMailConstants.PULL_CURSOR_REDIS_KEY);
        if (current != null && current >= endMillis) {
            return;
        }
        redisCursorStore.writeTimeCursor(HeartMailConstants.PULL_CURSOR_REDIS_KEY, endMillis);
        log.info("【{}】时间游标已推进, endTime={}", LOG_BIZ, queryEnd);
    }

    /**
     * 解析单批大小
     *
     * @return 单批最大封数
     */
    private int resolveMaxPerBatch() {
        Integer configured = heartProperties.getMail() == null ? null : heartProperties.getMail().getBatchSize();
        if (configured == null || configured <= 0) {
            return HeartMailConstants.DEFAULT_MAX_PER_ROUND;
        }
        return configured;
    }

    /**
     * 转换为 epoch millis
     *
     * @param time 时间
     * @return epoch millis
     */
    private long toEpochMillis(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /**
     * 按保存结果码记录统计
     *
     * @param result   执行结果
     * @param item     处理明细主体
     * @param saveCode 保存结果码（{@code SAVE_*}）
     */
    private void recordSaveResult(HeartMailPullResult result, HeartMailPullItem item, int saveCode) {
        if (saveCode == SAVE_FAILED) {
            result.recordFailure(item, "入库失败, 详见日志");
        } else if (saveCode == SAVE_SKIPPED) {
            result.recordSkip(item, "重复邮件或缺少去重键");
        } else {
            result.recordSuccess(item);
        }
    }

    /**
     * 保存单封邮件（幂等）
     *
     * <p>已存在且非失败状态的邮件直接跳过；失败邮件重新拉取后覆盖更新。
     * 附件落盘失败时保留失败状态并累计重试次数。</p>
     *
     * @param mail 邮件信息（含正文与临时附件）
     * @return 保存结果码
     */
    private int saveMail(HeartMailInfo mail) {
        String mailKey = resolveMailKey(mail);
        if (mailKey.startsWith(HeartMailConstants.MAIL_KEY_HASH_PREFIX)) {
            return saveSyntheticKeyMail(mail, mailKey);
        }
        HeartMailDO existing = heartMailMapper.selectOne(Wrappers.<HeartMailDO>lambdaQuery()
                .eq(HeartMailDO::getMailKey, mailKey));
        return doSaveMail(mail, mailKey, existing);
    }

    /**
     * 保存去重键缺失的邮件（内容摘要键，落失败状态待人工核对）
     *
     * <p>Message-ID 与 UID 均缺失时不再静默丢弃：按内容摘要键落库并置失败状态，
     * 由失败重试任务与告警暴露给人工处理。</p>
     *
     * @param mail    邮件信息
     * @param mailKey 内容摘要键
     * @return 保存结果码
     */
    private int saveSyntheticKeyMail(HeartMailInfo mail, String mailKey) {
        HeartMailDO existing = heartMailMapper.selectOne(Wrappers.<HeartMailDO>lambdaQuery()
                .eq(HeartMailDO::getMailKey, mailKey));
        HeartMailDO row = buildRow(mail, mailKey);
        failRow(row, "缺少 Message-ID 与 UID, 已按内容摘要键落库, 请人工核对", existing);
        deleteTempFiles(mail);
        if (existing == null) {
            heartMailMapper.insert(row);
        } else {
            row.setId(existing.getId());
            heartMailMapper.updateById(row);
        }
        log.warn("【{}】邮件缺少 Message-ID 与 UID, 已落失败状态, mailKey={}, subject={}",
                LOG_BIZ, mailKey, mail.getSubject());
        return SAVE_FAILED;
    }

    /**
     * 保存失败重试拉取的邮件（覆盖原有失败行）
     *
     * @param mail     邮件信息（按 UID 重拉）
     * @param existing 原失败邮件行，不为空
     * @return 保存结果码
     */
    private int saveMail(HeartMailInfo mail, HeartMailDO existing) {
        return doSaveMail(mail, resolveMailKey(mail), existing);
    }

    /**
     * 按去重键保存邮件行
     *
     * @param mail     邮件信息
     * @param mailKey  去重键
     * @param existing 已存在的邮件行，为空表示首次入库
     * @return 保存结果码
     */
    private int doSaveMail(HeartMailInfo mail, String mailKey, HeartMailDO existing) {
        if (existing != null && !HeartMailProcessStatusConstants.FAILED.equals(existing.getProcessStatus())) {
            log.info("【{}】邮件已入库, 跳过, mailKey={}, status={}",
                    LOG_BIZ, mailKey, existing.getProcessStatus());
            deleteTempFiles(mail);
            return SAVE_SKIPPED;
        }
        HeartMailDO row = buildRow(mail, mailKey);
        boolean failed = false;
        try {
            if (mail.getFetchError() != null) {
                failRow(row, mail.getFetchError(), existing);
                failed = true;
            } else {
                row.setAttachFiles(uploadAttachments(mail, mailKey));
                row.setProcessStatus(resolveStatus(mail));
                row.setFailReason("");
                row.setRetryCount(existing == null || existing.getRetryCount() == null
                        ? 0 : existing.getRetryCount());
            }
        } catch (Exception e) {
            log.error("【{}】附件落盘失败, mailKey={}, error={}", LOG_BIZ, mailKey, e.getMessage());
            failRow(row, e.getMessage(), existing);
            failed = true;
        } finally {
            deleteTempFiles(mail);
        }
        if (existing == null) {
            heartMailMapper.insert(row);
            return failed ? SAVE_FAILED : SAVE_INSERTED;
        }
        row.setId(existing.getId());
        heartMailMapper.updateById(row);
        return failed ? SAVE_FAILED : SAVE_UPDATED;
    }

    /**
     * 重试历史失败邮件
     *
     * <p>按 IMAP UID 精确重拉，不受当天时间窗口限制；重试超次置人工处理状态。</p>
     *
     * @param result 执行结果（累加重试统计）
     */
    private void retryFailedMails(HeartMailPullResult result) {
        List<HeartMailDO> failedRows = heartMailMapper.selectList(Wrappers.<HeartMailDO>lambdaQuery()
                .eq(HeartMailDO::getProcessStatus, HeartMailProcessStatusConstants.FAILED)
                .lt(HeartMailDO::getRetryCount, HeartMailConstants.MAX_RETRY)
                .orderByAsc(HeartMailDO::getCreatedAt)
                .last("LIMIT " + HeartMailConstants.DEFAULT_MAX_PER_ROUND));
        if (failedRows.isEmpty()) {
            return;
        }
        result.setRetried(failedRows.size());
        log.info("【{}】开始重试失败邮件, 共 {} 封", LOG_BIZ, failedRows.size());
        for (HeartMailDO row : failedRows) {
            HeartMailPullItem item = new HeartMailPullItem(row.getMailKey(), row.getSubject());
            if (row.getMailUid() == null) {
                log.info("【{}】失败邮件缺少 IMAP UID, 终止重试, mailKey={}", LOG_BIZ, row.getMailKey());
                failRow(row, "缺少 IMAP UID, 无法重试", row);
                heartMailMapper.updateById(row);
                result.recordFailure(item, "缺少 IMAP UID, 无法重试");
                continue;
            }
            try {
                HeartMailInfo mail = heartMailClient.fetchMailByUid(row.getMailUid());
                if (mail == null) {
                    failRow(row, "IMAP 中已不存在 UID=" + row.getMailUid() + " 的邮件", row);
                    heartMailMapper.updateById(row);
                    result.recordFailure(item, row.getFailReason());
                    continue;
                }
                String mailKey = resolveMailKey(mail);
                if (!mailKey.equals(row.getMailKey())) {
                    HeartMailDO duplicate = heartMailMapper.selectOne(Wrappers.<HeartMailDO>lambdaQuery()
                            .eq(HeartMailDO::getMailKey, mailKey));
                    if (duplicate != null) {
                        row.setProcessStatus(HeartMailProcessStatusConstants.SKIP);
                        row.setRetryCount(HeartMailConstants.MAX_RETRY);
                        row.setFailReason(truncate("重复邮件, 已存在 mailKey=" + mailKey, 1000));
                        heartMailMapper.updateById(row);
                        deleteTempFiles(mail);
                        log.info("【{}】重试邮件已存在同内容记录, 终止重试, mailKey={}, duplicateId={}",
                                LOG_BIZ, mailKey, duplicate.getId());
                        result.recordSkip(item, row.getFailReason());
                        continue;
                    }
                }
                recordSaveResult(result, item, saveMail(mail, row));
            } catch (Exception e) {
                failRow(row, e.getMessage(), row);
                heartMailMapper.updateById(row);
                result.recordFailure(item, "重试异常: " + e.getMessage());
                log.error("【{}】失败邮件重试异常, mailKey={}, error={}",
                        LOG_BIZ, row.getMailKey(), e.getMessage());
            }
        }
    }

    /**
     * 上传 PDF 附件至文件服务器，返回附件元信息数组
     *
     * <p>同一邮件内按 SHA-256 去重，落盘目录使用清洗后的 mailKey，重试覆盖写幂等。</p>
     *
     * @param mail    邮件信息
     * @param mailKey 去重键
     * @return 附件数组：[{name, sha256, path, size}]
     */
    private List<Map<String, Object>> uploadAttachments(HeartMailInfo mail, String mailKey) {
        List<Map<String, Object>> files = new ArrayList<>();
        if (mail.getAttachments() == null || mail.getAttachments().isEmpty()) {
            return files;
        }
        Set<String> shaSet = new HashSet<>();
        String fileIdPrefix = sanitizeFileId(mailKey);
        int index = 0;
        for (HeartMailAttachmentInfo attachment : mail.getAttachments()) {
            if (!shaSet.add(attachment.getSha256())) {
                continue;
            }
            String url = fileServerUploadClient.uploadFile(Path.of(attachment.getTempFilePath()),
                    attachment.getName(), fileIdPrefix + "_" + index++);
            Map<String, Object> file = new LinkedHashMap<>();
            file.put("name", attachment.getName());
            file.put("sha256", attachment.getSha256());
            file.put("path", url);
            file.put("size", attachment.getSize());
            files.add(file);
        }
        return files;
    }

    /**
     * 组装邮件行
     *
     * @param mail    邮件信息
     * @param mailKey 去重键
     * @return 邮件数据 DO
     */
    private HeartMailDO buildRow(HeartMailInfo mail, String mailKey) {
        HeartMailDO row = new HeartMailDO();
        row.setMailKey(mailKey);
        row.setMailUid(mail.getUid());
        row.setMessageId(mail.getMessageId());
        row.setSubject(truncate(mail.getSubject(), 500));
        row.setFromAddress(truncate(mail.getFrom(), 255));
        row.setReceivedAt(mail.getReceivedAt());
        row.setBodyText(mail.getBodyText());
        row.setBodyHtml(mail.getBodyHtml());
        row.setRetryCount(0);
        return row;
    }

    /**
     * 标记邮件失败并累计重试次数
     *
     * @param row      邮件行
     * @param reason   失败原因
     * @param existing 已存在的邮件行，为空表示首次入库
     */
    private void failRow(HeartMailDO row, String reason, HeartMailDO existing) {
        int retry = existing == null || existing.getRetryCount() == null
                ? 1 : existing.getRetryCount() + 1;
        row.setRetryCount(retry);
        row.setProcessStatus(retry >= HeartMailConstants.MAX_RETRY
                ? HeartMailProcessStatusConstants.MANUAL_REVIEW
                : HeartMailProcessStatusConstants.FAILED);
        row.setFailReason(truncate(reason, 1000));
    }

    /**
     * 校验发件人白名单与 PO 标识，返回流程状态
     *
     * <p>仅发件人在白名单内且主题/正文包含 PO 关键字时进入主流程，
     * 其余邮件照常入库但置 {@code SKIP}。</p>
     *
     * @param mail 邮件信息
     * @return MAIL_RECEIVED 或 SKIP
     */
    private String resolveStatus(HeartMailInfo mail) {
        String sender = extractAddress(mail.getFrom());
        boolean heartMail = sender != null
                && (matchesSenderDomain(sender)
                || HeartMailConstants.SENDER_WHITELIST.stream().anyMatch(address -> address.equalsIgnoreCase(sender)));
        if (heartMail && containsPoKeyword(mail)) {
            return HeartMailProcessStatusConstants.MAIL_RECEIVED;
        }
        log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                "非 Heart PO 邮件, 置 SKIP, uid=" + mail.getUid()
                        + ", subject=" + truncate(mail.getSubject(), 200)));
        return HeartMailProcessStatusConstants.SKIP;
    }

    /**
     * 判断发件人地址是否属于 Heart 业务域名
     *
     * <p>按后缀 {@link HeartMailConstants#SENDER_DOMAIN_SUFFIX} 匹配，忽略大小写；
     * 含 {@code @} 且要求整段后缀，因此 {@code @mail.heart-jp.com} 等子域不命中。</p>
     *
     * @param address 邮箱地址
     * @return 是否命中
     */
    private boolean matchesSenderDomain(String address) {
        return address.toLowerCase(java.util.Locale.ROOT).endsWith(HeartMailConstants.SENDER_DOMAIN_SUFFIX);
    }

    /**
     * 从 From 头中提取邮箱地址
     *
     * <p>兼容 {@code Heart <ycho@heart-jp.com>} 与纯地址两种格式。</p>
     *
     * @param from 原始发件人
     * @return 邮箱地址；无法提取时返回 null
     */
    private String extractAddress(String from) {
        if (!StringUtils.hasText(from)) {
            return null;
        }
        String value = from.trim();
        int left = value.lastIndexOf('<');
        int right = value.lastIndexOf('>');
        if (left >= 0 && right > left) {
            value = value.substring(left + 1, right).trim();
        }
        return value.isEmpty() ? null : value;
    }

    /**
     * 判断主题或正文是否包含 PO 标识
     *
     * <p>忽略大小写做包含匹配，正文同时检查纯文本与 HTML 两种形态。</p>
     *
     * @param mail 邮件信息
     * @return 是否包含 PO 标识
     */
    private boolean containsPoKeyword(HeartMailInfo mail) {
        return containsIgnoreCase(mail.getSubject())
                || containsIgnoreCase(mail.getBodyText())
                || containsIgnoreCase(mail.getBodyHtml());
    }

    /**
     * 忽略大小写判断文本是否包含 PO 关键字
     *
     * @param text 待判断文本
     * @return 是否命中
     */
    private boolean containsIgnoreCase(String text) {
        return StringUtils.hasText(text)
                && text.toLowerCase(java.util.Locale.ROOT).contains(HeartMailConstants.PO_KEYWORD);
    }

    /**
     * 解析去重键：优先 Message-ID，其次 UID，均缺失时按内容摘要合成
     *
     * @param mail 邮件信息
     * @return 去重键，永不为 null
     */
    private String resolveMailKey(HeartMailInfo mail) {
        if (StringUtils.hasText(mail.getMessageId())) {
            return mail.getMessageId().trim();
        }
        if (mail.getUid() != null) {
            return HeartMailConstants.MAIL_KEY_UID_PREFIX + mail.getUid();
        }
        String content = mail.getSubject() + "|" + mail.getFrom()
                + "|" + mail.getReceivedAt();
        return HeartMailConstants.MAIL_KEY_HASH_PREFIX + sha256Hex(content);
    }

    /**
     * 计算 SHA-256 十六进制摘要
     *
     * @param text 原文
     * @return 小写十六进制摘要
     */
    private String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    /**
     * 清洗邮件去重键，作为落盘子目录名
     *
     * @param mailKey 去重键
     * @return 仅含字母/数字/点/下划线/中划线的目录名，最长 80 字符
     */
    private String sanitizeFileId(String mailKey) {
        String sanitized = mailKey.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("[. ]+$", "");
        return sanitized.length() > 80 ? sanitized.substring(0, 80) : sanitized;
    }

    /**
     * 删除邮件临时附件文件（忽略异常）
     *
     * @param mail 邮件信息
     */
    private void deleteTempFiles(HeartMailInfo mail) {
        if (mail.getAttachments() == null) {
            return;
        }
        for (HeartMailAttachmentInfo attachment : mail.getAttachments()) {
            if (!StringUtils.hasText(attachment.getTempFilePath())) {
                continue;
            }
            try {
                Files.deleteIfExists(Path.of(attachment.getTempFilePath()));
            } catch (Exception e) {
                log.warn("【{}】删除临时附件失败, path={}, error={}",
                        LOG_BIZ, attachment.getTempFilePath(), e.getMessage());
            }
        }
    }

    /**
     * 解析开始时间
     *
     * @param startTime 入参开始时间
     * @return 实际开始时间
     */
    private LocalDateTime resolveStart(LocalDateTime startTime) {
        return startTime == null ? LocalDate.now().atStartOfDay() : startTime;
    }

    /**
     * 解析结束时间
     *
     * @param endTime 入参结束时间
     * @return 实际结束时间
     */
    private LocalDateTime resolveEnd(LocalDateTime endTime) {
        return endTime == null ? LocalDate.now().atTime(HeartMailConstants.DEFAULT_END_TIME) : endTime;
    }

    /**
     * 校验时间区间
     *
     * @param queryStart 开始时间
     * @param queryEnd   结束时间
     */
    private void validateRange(LocalDateTime queryStart, LocalDateTime queryEnd) {
        if (queryEnd.isBefore(queryStart)) {
            log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                    "拉取终止：结束时间早于开始时间, startTime=" + queryStart + ", endTime=" + queryEnd));
            throw new BizException(ResultCode.PARAM_INVALID, "结束时间不能早于开始时间");
        }
    }

    /**
     * 按字符上限截断
     *
     * @param text  原始文本
     * @param limit 最大字符数
     * @return 截断后文本
     */
    private String truncate(String text, int limit) {
        if (text == null || text.length() <= limit) {
            return text;
        }
        return text.substring(0, limit);
    }
}
