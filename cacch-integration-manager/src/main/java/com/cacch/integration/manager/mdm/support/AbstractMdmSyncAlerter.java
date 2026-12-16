package com.cacch.integration.manager.mdm.support;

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
 * 子类只需提供本业务域的日志前缀、阶段文案与长度上限。所有告警方法为 final，
 * 子类不得改变文案结构与兜底语义。</p>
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
     * 构造器注入企微消息 Manager
     *
     * @param weComMessageManager 企微应用消息 Manager
     */
    protected AbstractMdmSyncAlerter(IWeComMessageManager weComMessageManager) {
        this.weComMessageManager = weComMessageManager;
    }

    /**
     * 本业务域的告警配置（日志前缀、阶段文案、样例与长度上限）
     *
     * @return 告警配置
     */
    protected abstract AlertProfile profile();

    @Override
    public final void alertSourceFetchFailure(String etlBatchNo, Throwable error) {
        AlertProfile profile = profile();
        send(profile, buildContent(etlBatchNo, profile.stageSourceFetch(), "原因=" + reasonOf(profile, error)));
    }

    @Override
    public final void alertIngestFailure(String etlBatchNo, BatchProcessResult<String> result) {
        AlertProfile profile = profile();
        String stats = String.format("统计=总数%d/成功%d/跳过%d/失败%d",
                result.getTotalCount(), result.getSuccessCount(), result.getSkipCount(), result.getFailureCount());
        send(profile, buildContent(etlBatchNo, profile.stageIngest(), stats, "样例=" + failureSample(profile, result)));
    }

    @Override
    public final void alertDisableMissingFailure(String etlBatchNo, Throwable error) {
        AlertProfile profile = profile();
        send(profile, buildContent(etlBatchNo, profile.stageDisable(), "原因=" + reasonOf(profile, error)));
    }

    @Override
    public final void alertVerifyWithOdsFailure(String etlBatchNo, Throwable error) {
        AlertProfile profile = profile();
        send(profile, buildContent(etlBatchNo, profile.stageVerify(), "原因=" + reasonOf(profile, error)));
    }

    @Override
    public final void alertVerifyMismatch(String etlBatchNo, String verifySummary) {
        AlertProfile profile = profile();
        send(profile, buildContent(etlBatchNo, profile.stageVerify(), "明细=" + trimText(profile, verifySummary, profile.reasonMaxLength())));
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
     * 提取失败明细样例，最多 {@link AlertProfile#sampleLimit()} 条
     *
     * @param profile 告警配置
     * @param result  逐条落库统计
     * @return 样例文本，无失败明细时返回「无」
     */
    private String failureSample(AlertProfile profile, BatchProcessResult<String> result) {
        if (result == null || CollectionUtils.isEmpty(result.getDetails())) {
            return "无";
        }
        StringBuilder sample = new StringBuilder();
        int count = 0;
        for (BatchProcessDetail<String> detail : result.getDetails()) {
            if (detail.getStatus() != BatchProcessStatus.FAILURE) {
                continue;
            }
            if (count >= profile.sampleLimit()) {
                sample.append("…");
                break;
            }
            if (count > 0) {
                sample.append("; ");
            }
            sample.append(detail.getItem()).append('(')
                    .append(trimText(profile, detail.getReason(), profile.reasonMaxLength()))
                    .append(')');
            count++;
        }
        return count == 0 ? "无" : sample.toString();
    }

    /**
     * 提取异常原因，超长截断
     *
     * @param profile 告警配置
     * @param error   异常
     * @return 异常原因
     */
    private String reasonOf(AlertProfile profile, Throwable error) {
        if (error == null) {
            return "未知异常";
        }
        String message = error.getMessage();
        return trimText(profile, StringUtils.hasText(message) ? message : error.getClass().getSimpleName(), profile.reasonMaxLength());
    }

    /**
     * 发送告警（兜底异常，不向调用方抛出）
     *
     * @param profile 告警配置
     * @param content 告警正文
     */
    private void send(AlertProfile profile, String content) {
        String finalContent = trimText(profile, content, profile.contentMaxLength());
        try {
            // 接收人传 null：使用 wecom.message.default-users
            weComMessageManager.sendText(null, profile.logBiz(), finalContent);
            log.info("【{}】告警已推送, content={}", profile.logBiz(), finalContent);
        } catch (Exception e) {
            log.info("【{}】告警推送终止, reason={}", profile.logBiz(), e.getMessage());
            log.error("【{}】告警推送失败", profile.logBiz(), e);
        }
    }

    /**
     * 文本超长截断
     *
     * @param profile   告警配置
     * @param text      原文本
     * @param maxLength 最大长度
     * @return 截断后文本
     */
    private String trimText(AlertProfile profile, String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return text.length() > maxLength ? text.substring(0, maxLength) + profile.truncatedSuffix() : text;
    }

    /**
     * 业务域告警配置
     *
     * @param logBiz           日志业务前缀（如「部门主数据」）
     * @param stageSourceFetch 告警阶段：源系统拉取
     * @param stageIngest      告警阶段：逐条落库
     * @param stageDisable     告警阶段：停用比对
     * @param stageVerify      告警阶段：一致性核对
     * @param sampleLimit      失败样例最大条数
     * @param contentMaxLength 告警正文最大长度
     * @param reasonMaxLength  单条原因最大长度
     * @param truncatedSuffix  截断后缀
     */
    protected record AlertProfile(
            String logBiz,
            String stageSourceFetch,
            String stageIngest,
            String stageDisable,
            String stageVerify,
            int sampleLimit,
            int contentMaxLength,
            int reasonMaxLength,
            String truncatedSuffix
    ) {
    }
}
