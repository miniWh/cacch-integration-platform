package com.cacch.integration.manager.heart.flow;

import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;

import java.util.function.Consumer;

/**
 * Heart 流程阶段
 *
 * <p>一个阶段对应一次可独立失败的业务动作；失败时由 {@link HeartFlowExecutor}
 * 统一记录日志并按 {@link #failureAlert()} 发送企微告警（为空则不告警）。</p>
 *
 * @param name         阶段名称，用于日志与告警去重
 * @param failureAlert 阶段异常告警类型，为空表示不告警
 * @param action       阶段执行逻辑
 * @author hongfu_zhou@cacch.com
 */
public record HeartFlowStage(String name, WebhookAlertEnum failureAlert, Consumer<HeartFlowContext> action) {

    /**
     * 执行阶段逻辑
     *
     * @param context 流程上下文
     */
    public void execute(HeartFlowContext context) {
        action.accept(context);
    }
}
