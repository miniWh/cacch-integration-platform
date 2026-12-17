package com.cacch.integration.manager.mdm.emp.incremental.support;

import com.cacch.integration.common.constant.mdm.MdmEmpLogConstants;
import com.cacch.integration.common.constant.mdm.MdmSyncAlertConstants;
import com.cacch.integration.common.dto.batch.BatchProcessDetail;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.dto.batch.BatchProcessStatus;
import com.cacch.integration.manager.wecom.api.IWeComMessageManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 人员增量同步告警 —— 通过企业微信自建应用消息推送给默认接收人
 *
 * <p>告警文案结构与部门/岗位等子域保持一致（阶段 + 统计 + 失败样例），发送失败仅记 ERROR，
 * 不向调用方抛出，避免改变增量同步主流程语义。每轮同步独立推送，不做去重。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MdmEmpIncrementalSyncAlerter {

    private final IWeComMessageManager weComMessageManager;

    /**
     * Pull 阶段整轮异常
     *
     * @param errorMessage 错误摘要
     * @param error        原始异常，可为 null
     */
    public void alertPullStage(String errorMessage, Throwable error) {
        send(buildContent(MdmSyncAlertConstants.STAGE_SOURCE_FETCH,
                "明细=从 iHR 拉取 additions/modifications 入队 stg_staff_record 失败",
                "原因=" + reasonOf(errorMessage, error)));
    }

    /**
     * Process 阶段整轮异常
     *
     * @param errorMessage 错误摘要
     * @param error        原始异常，可为 null
     * @param limit        认领上限
     */
    public void alertProcessStage(String errorMessage, Throwable error, int limit) {
        send(buildContent(MdmSyncAlertConstants.STAGE_INGEST,
                "明细=limit=" + limit + "，从 stg_staff_record 认领并落库整轮终止",
                "原因=" + reasonOf(errorMessage, error)));
    }

    /**
     * Process 阶段单批部分员工失败
     *
     * @param result 本轮处理统计
     * @param limit  认领上限
     */
    public void alertProcessPartialFailure(BatchProcessResult<String> result, int limit) {
        String stats = String.format("统计=limit%d/总数%d/成功%d/跳过%d/失败%d",
                limit, result.getTotalCount(), result.getSuccessCount(),
                result.getSkipCount(), result.getFailureCount());
        send(buildContent(MdmSyncAlertConstants.STAGE_INGEST, stats,
                "样例=" + failureSample(result),
                "处理=请按工号核对 iHR 数据与主档后重新入队"));
    }

    /**
     * 拼装告警正文：阶段 + 各明细行
     *
     * @param stage 告警阶段
     * @param lines 明细行
     * @return 告警正文
     */
    private String buildContent(String stage, String... lines) {
        StringBuilder content = new StringBuilder("阶段=").append(stage);
        for (String line : lines) {
            content.append('\n').append(line);
        }
        return content.toString();
    }

    /**
     * 提取失败明细样例，最多 {@link MdmSyncAlertConstants#ALERT_SAMPLE_LIMIT} 条
     *
     * @param result 本轮处理统计
     * @return 样例文本，无失败明细时返回「无」
     */
    private String failureSample(BatchProcessResult<String> result) {
        if (result == null || result.getDetails() == null || result.getDetails().isEmpty()) {
            return "无";
        }
        StringBuilder sample = new StringBuilder();
        int count = 0;
        for (BatchProcessDetail<String> detail : result.getDetails()) {
            if (detail.getStatus() != BatchProcessStatus.FAILURE) {
                continue;
            }
            if (count >= MdmSyncAlertConstants.ALERT_SAMPLE_LIMIT) {
                sample.append(MdmSyncAlertConstants.ALERT_TRUNCATED_SUFFIX);
                break;
            }
            if (count > 0) {
                sample.append("; ");
            }
            sample.append(detail.getItem());
            if (StringUtils.hasText(detail.getReason())) {
                sample.append('(')
                        .append(trimText(detail.getReason(), MdmSyncAlertConstants.ALERT_REASON_MAX_LENGTH))
                        .append(')');
            }
            count++;
        }
        if (result.isDetailsTruncated()) {
            sample.append(MdmSyncAlertConstants.ALERT_TRUNCATED_SUFFIX);
        }
        return count == 0 ? "无" : sample.toString();
    }

    /**
     * 提取异常原因（摘要优先，异常兜底），超长截断
     *
     * @param errorMessage 错误摘要
     * @param error        原始异常，可为 null
     * @return 异常原因
     */
    private String reasonOf(String errorMessage, Throwable error) {
        if (StringUtils.hasText(errorMessage)) {
            return trimText(errorMessage, MdmSyncAlertConstants.ALERT_REASON_MAX_LENGTH);
        }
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
            weComMessageManager.sendMessage(null, MdmEmpLogConstants.LOG_BIZ, null, finalContent);
            log.info("【{}】告警已推送, content={}", MdmEmpLogConstants.LOG_BIZ, finalContent);
        } catch (Exception e) {
            log.info("【{}】告警推送终止, reason={}", MdmEmpLogConstants.LOG_BIZ, e.getMessage());
            log.error("【{}】告警推送失败", MdmEmpLogConstants.LOG_BIZ, e);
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
