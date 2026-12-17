package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmSyncAlertConstants;
import com.cacch.integration.common.dto.batch.BatchProcessDetail;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.dto.batch.BatchProcessStatus;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * MDM 主数据同步告警模板基类 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>固化告警文案结构与发送兜底逻辑（批次号 + 阶段 + 明细行，正文、原因按上限截断），
 * 子类只需声明本业务域的日志前缀。所有告警方法为 final，子类不得改变文案结构与兜底语义。</p>
 *
 * <p>每轮同步独立推送，不做去重；环境与业务前缀由 {@link IWeComMessageManager} 统一拼接。
 * 发送失败仅记 ERROR，不向调用方抛出，避免改变同步主流程语义。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
public abstract class AbstractMdmSyncAlerter implements MdmSyncAlerter {

    private final IWeComMessageManager weComMessageManager;

    /**
     * 日志业务前缀（如「部门主数据」）
     */
    private final String logBiz;

    /**
     * 构造器注入企微消息 Manager 并绑定业务日志前缀
     *
     * @param weComMessageManager 企微应用消息 Manager
     * @param logBiz              日志业务前缀，取自各子域 {@code {域}LogConstants.LOG_BIZ}
     */
    protected AbstractMdmSyncAlerter(IWeComMessageManager weComMessageManager, String logBiz) {
        this.weComMessageManager = weComMessageManager;
        this.logBiz = logBiz;
    }

    @Override
    public final void alertSourceFetchFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_SOURCE_FETCH, "原因=" + reasonOf(error)));
    }

    @Override
    public final void alertIngestFailure(String etlBatchNo, BatchProcessResult<String> result) {
        String stats = String.format("统计=总数%d/成功%d/跳过%d/失败%d",
                result.getTotalCount(), result.getSuccessCount(), result.getSkipCount(), result.getFailureCount());
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_INGEST, stats, "样例=" + failureSample(result)));
    }

    @Override
    public final void alertDisableMissingFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_DISABLE, "原因=" + reasonOf(error)));
    }

    @Override
    public final void alertVerifyWithOdsFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_VERIFY, "原因=" + reasonOf(error)));
    }

    @Override
    public final void alertVerifyMismatch(String etlBatchNo, String verifySummary) {
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_VERIFY,
                "明细=" + trimText(verifySummary, MdmSyncAlertConstants.ALERT_REASON_MAX_LENGTH)));
    }

    @Override
    public final void alertPublishBlocked(String etlBatchNo, String blockedSummary) {
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_DQ_GATE,
                "明细=" + trimText(blockedSummary, MdmSyncAlertConstants.ALERT_REASON_MAX_LENGTH),
                "处理=请修正数据质量问题后重新同步，质量恢复后自动补发事件"));
    }

    @Override
    public final void alertBackfillFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmSyncAlertConstants.STAGE_BACKFILL, "原因=" + reasonOf(error)));
    }

    /**
     * 拼装告警正文：批次号 + 阶段 + 各明细行
     *
     * @param etlBatchNo ETL 批次号
     * @param stage      告警阶段
     * @param lines      明细行
     * @return 告警正文
     */
    private String buildContent(String etlBatchNo, String stage, String... lines) {
        StringBuilder content = new StringBuilder("批次号=").append(etlBatchNo).append('\n').append("阶段=").append(stage);
        for (String line : lines) {
            content.append('\n').append(line);
        }
        return content.toString();
    }

    /**
     * 提取失败明细样例，最多 {@link MdmSyncAlertConstants#ALERT_SAMPLE_LIMIT} 条
     *
     * @param result 逐条落库统计
     * @return 样例文本，无失败明细时返回「无」
     */
    private String failureSample(BatchProcessResult<String> result) {
        if (result == null || CollectionUtils.isEmpty(result.getDetails())) {
            return "无";
        }
        StringBuilder sample = new StringBuilder();
        int count = 0;
        for (BatchProcessDetail<String> detail : result.getDetails()) {
            if (detail.getStatus() != BatchProcessStatus.FAILURE) {
                continue;
            }
            if (count >= MdmSyncAlertConstants.ALERT_SAMPLE_LIMIT) {
                sample.append("…");
                break;
            }
            if (count > 0) {
                sample.append("; ");
            }
            sample.append(detail.getItem()).append('(')
                    .append(trimText(detail.getReason(), MdmSyncAlertConstants.ALERT_REASON_MAX_LENGTH))
                    .append(')');
            count++;
        }
        return count == 0 ? "无" : sample.toString();
    }

    /**
     * 提取异常原因，超长截断
     *
     * @param error 异常
     * @return 异常原因
     */
    private String reasonOf(Throwable error) {
        if (error == null) {
            return "未知异常";
        }
        String message = error.getMessage();
        return trimText(StringUtils.hasText(message) ? message : error.getClass().getSimpleName(),
                MdmSyncAlertConstants.ALERT_REASON_MAX_LENGTH);
    }

    /**
     * 发送告警（兜底异常，不向调用方抛出）
     *
     * @param content 告警正文
     */
    private void send(String content) {
        String finalContent = trimText(content, MdmSyncAlertConstants.ALERT_CONTENT_MAX_LENGTH);
        try {
            // 接收人传 null：使用 wecom.message.default-users；msgType 传 null：使用默认 markdown
            weComMessageManager.sendMessage(null, logBiz, null, finalContent);
            log.info("【{}】告警已推送, content={}", logBiz, finalContent);
        } catch (Exception e) {
            log.info("【{}】告警推送终止, reason={}", logBiz, e.getMessage());
            log.error("【{}】告警推送失败", logBiz, e);
        }
    }

    /**
     * 文本超长截断
     *
     * @param text      原文本
     * @param maxLength 最大长度
     * @return 截断后文本
     */
    private String trimText(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return text.length() > maxLength
                ? text.substring(0, maxLength) + MdmSyncAlertConstants.ALERT_TRUNCATED_SUFFIX
                : text;
    }
}
