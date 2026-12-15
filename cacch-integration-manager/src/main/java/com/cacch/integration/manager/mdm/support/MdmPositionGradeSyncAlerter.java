package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmPositionGradeAlertConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.common.dto.batch.BatchProcessDetail;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.dto.batch.BatchProcessStatus;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * 职级主数据同步告警实现 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>每轮同步独立推送，不做去重；环境与业务前缀由 {@link IWeComMessageManager} 统一拼接。
 * 发送失败仅记 ERROR，不影响同步主流程。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MdmPositionGradeSyncAlerter implements MdmSyncAlerter {

    private final IWeComMessageManager weComMessageManager;

    @Override
    public void alertSourceFetchFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmPositionGradeAlertConstants.STAGE_SOURCE_FETCH, "原因=" + reasonOf(error)));
    }

    @Override
    public void alertIngestFailure(String etlBatchNo, BatchProcessResult<String> result) {
        String stats = String.format("统计=总数%d/成功%d/跳过%d/失败%d",
                result.getTotalCount(), result.getSuccessCount(), result.getSkipCount(), result.getFailureCount());
        send(buildContent(etlBatchNo, MdmPositionGradeAlertConstants.STAGE_INGEST, stats, "样例=" + failureSample(result)));
    }

    @Override
    public void alertDisableMissingFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmPositionGradeAlertConstants.STAGE_DISABLE, "原因=" + reasonOf(error)));
    }

    @Override
    public void alertVerifyWithOdsFailure(String etlBatchNo, Throwable error) {
        send(buildContent(etlBatchNo, MdmPositionGradeAlertConstants.STAGE_VERIFY, "原因=" + reasonOf(error)));
    }

    @Override
    public void alertVerifyMismatch(String etlBatchNo, String verifySummary) {
        send(buildContent(etlBatchNo, MdmPositionGradeAlertConstants.STAGE_VERIFY,
                "明细=" + trimText(verifySummary, MdmPositionGradeAlertConstants.ALERT_REASON_MAX_LENGTH)));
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
     * 提取失败明细样例，最多 {@link MdmPositionGradeAlertConstants#ALERT_SAMPLE_LIMIT} 条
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
            if (count >= MdmPositionGradeAlertConstants.ALERT_SAMPLE_LIMIT) {
                sample.append("…");
                break;
            }
            if (count > 0) {
                sample.append("; ");
            }
            sample.append(detail.getItem()).append('(')
                    .append(trimText(detail.getReason(), MdmPositionGradeAlertConstants.ALERT_REASON_MAX_LENGTH))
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
        return trimText(StringUtils.hasText(message) ? message : error.getClass().getSimpleName(), MdmPositionGradeAlertConstants.ALERT_REASON_MAX_LENGTH);
    }

    /**
     * 发送告警（兜底异常，不向调用方抛出）
     *
     * @param content 告警正文
     */
    private void send(String content) {
        String finalContent = trimText(content, MdmPositionGradeAlertConstants.ALERT_CONTENT_MAX_LENGTH);
        try {
            // 接收人传 null：使用 wecom.message.default-users
            weComMessageManager.sendText(null, MdmPositionGradeLogConstants.LOG_BIZ, finalContent);
            log.info("【{}】告警已推送, content={}", MdmPositionGradeLogConstants.LOG_BIZ, finalContent);
        } catch (Exception e) {
            log.info("【{}】告警推送终止, reason={}", MdmPositionGradeLogConstants.LOG_BIZ, e.getMessage());
            log.error("【{}】告警推送失败", MdmPositionGradeLogConstants.LOG_BIZ, e);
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
                ? text.substring(0, maxLength) + MdmPositionGradeAlertConstants.ALERT_TRUNCATED_SUFFIX
                : text;
    }
}
