package com.cacch.integration.manager.mdm.model;

/**
 * 人员事件分发单轮执行结果
 *
 * <p>本阶段只生成待人工核对的投递明细，不调用下游接口，因此没有投递成功 / 失败计数。</p>
 *
 * @param skipped     是否跳过本轮（开关关闭或上一轮尚未结束）
 * @param distributed 本轮生成明细的事件条数
 * @param pending     累计待核对明细条数（全部启用下游）
 * @author hongfu_zhou@cacch.com
 */
public record MdmEmpDispatchRoundResult(boolean skipped, int distributed, int pending) {

    /**
     * 跳过结果
     *
     * @return 跳过结果
     */
    public static MdmEmpDispatchRoundResult skippedResult() {
        return new MdmEmpDispatchRoundResult(true, 0, 0);
    }
}
