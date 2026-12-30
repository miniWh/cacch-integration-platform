package com.cacch.integration.manager.mdm.support.model;

/**
 * 单条投递处理结果
 *
 * <p>{@code retryable=true} 表示暂时性失败（网络、限流、父部门未就绪等），{@code false} 表示业务性失败；
 * 该标志仅用于日志与告警措辞，两种失败均直接置 {@code FAILED} 终态，不再自动重试。</p>
 *
 * <p>{@code deferred=true} 表示投递开关关闭：请求参数已落库，未调用下游接口，
 * 明细保持待投递状态，开关打开后可继续推送。</p>
 *
 * @param success   是否成功
 * @param retryable 失败时是否为暂时性失败
 * @param deferred  是否为开关关闭导致的暂缓
 * @param error     失败或暂缓原因
 * @author hongfu_zhou@cacch.com
 */
public record TargetDispatchResult(boolean success, boolean retryable, boolean deferred, String error) {

    /**
     * 成功结果
     *
     * @return 成功结果
     */
    public static TargetDispatchResult ok() {
        return new TargetDispatchResult(true, false, false, null);
    }

    /**
     * 可重试失败结果
     *
     * @param error 失败原因
     * @return 可重试失败结果
     */
    public static TargetDispatchResult retry(String error) {
        return new TargetDispatchResult(false, true, false, error);
    }

    /**
     * 业务性失败结果（需人工介入）
     *
     * @param error 失败原因
     * @return 业务性失败结果
     */
    public static TargetDispatchResult businessFail(String error) {
        return new TargetDispatchResult(false, false, false, error);
    }

    /**
     * 暂缓结果：请求参数已落库，未发送，明细保持待投递
     *
     * @param reason 暂缓原因
     * @return 暂缓结果
     */
    public static TargetDispatchResult deferred(String reason) {
        return new TargetDispatchResult(false, false, true, reason);
    }
}
