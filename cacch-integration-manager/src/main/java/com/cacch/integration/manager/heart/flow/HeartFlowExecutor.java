package com.cacch.integration.manager.heart.flow;

import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.dto.wecom.WebhookAlertCommand;
import com.cacch.integration.manager.wecom.api.IWeComWebhookManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Heart 流程阶段执行器
 *
 * <p>按顺序执行阶段，单阶段异常不阻塞后续阶段；异常统一记录 ERROR 日志，
 * 阶段声明了告警类型时再发送企微告警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeartFlowExecutor {

    private static final String LOG_BIZ = HeartOrderLogConstants.LOG_BIZ;

    private final IWeComWebhookManager weComWebhookManager;

    /**
     * 依次执行流程阶段
     *
     * @param context 流程上下文
     * @param stages  阶段列表
     */
    public void execute(HeartFlowContext context, List<HeartFlowStage> stages) {
        for (HeartFlowStage stage : stages) {
            long begin = System.currentTimeMillis();
            try {
                stage.execute(context);
                log.info("【{}】流程阶段完成, roundId={}, stage={}, 耗时={}ms",
                        LOG_BIZ, context.getRoundId(), stage.name(), System.currentTimeMillis() - begin);
            } catch (Exception e) {
                log.error("【{}】流程阶段异常, roundId={}, stage={}, 耗时={}ms",
                        LOG_BIZ, context.getRoundId(), stage.name(), System.currentTimeMillis() - begin, e);
                alertStageFailure(context, stage, e);
            }
        }
    }

    /**
     * 发送阶段异常告警
     *
     * @param context 流程上下文
     * @param stage   异常阶段
     * @param error   异常对象
     */
    private void alertStageFailure(HeartFlowContext context, HeartFlowStage stage, Exception error) {
        if (stage.failureAlert() == null) {
            return;
        }
        try {
            weComWebhookManager.sendAlert(WebhookAlertCommand.builder(stage.failureAlert())
                    .context("roundId=" + context.getRoundId())
                    .detail("阶段「" + stage.name() + "」异常，已跳过并继续后续阶段")
                    .error(error)
                    .dedupId(context.getRoundId() + ":" + stage.name())
                    .build());
        } catch (Exception e) {
            log.error("【{}】阶段异常告警发送失败, roundId={}, stage={}",
                    LOG_BIZ, context.getRoundId(), stage.name(), e);
        }
    }
}
