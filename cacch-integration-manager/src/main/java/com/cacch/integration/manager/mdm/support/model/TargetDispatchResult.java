package com.cacch.integration.manager.mdm.support.model;

/**
 * 单条投递处理结果
 *
 * <p>{@code retryable=true} 表示属于临时性失败（网络、限流、父部门未就绪等），
 * 明细回置 {@code PENDING} 参与下一轮；{@code false} 表示业务性失败，
 * 明细置 {@code FAILED} 需人工关注，但同样参与下一轮认领。</p>
 *
 * @param success   是否成功
 * @param retryable 失败时是否可重试
 * @param error     失败原因
 * @author hongfu_zhou@cacch.com
 */
public record TargetDispatchResult(boolean success, boolean retryable, String error) {

    /**
     * 成功结果
     *
     * @return 成功结果
     */
    public static TargetDispatchResult ok() {
        return new TargetDispatchResult(true, false, null);
    }

    /**
     * 可重试失败结果
     *
     * @param error 失败原因
     * @return 可重试失败结果
     */
    public static TargetDispatchResult retry(String error) {
        return new TargetDispatchResult(false, true, error);
    }

    /**
     * 业务性失败结果（需人工介入）
     *
     * @param error 失败原因
     * @return 业务性失败结果
     */
    public static TargetDispatchResult businessFail(String error) {
        return new TargetDispatchResult(false, false, error);
    }
}
