package com.cacch.integration.manager.mdm.model;

/**
 * 人员事件分发单轮执行结果
 *
 * @param skipped     是否跳过本轮（开关关闭或上一轮尚未结束）
 * @param distributed 本轮生成明细的事件条数
 * @param processed   本轮推送企微成功条数
 * @param failed      本轮推送企微失败条数
 * @param pending     累计待推送明细条数（全部启用下游）
 * @author hongfu_zhou@cacch.com
 */
public record MdmEmpDispatchRoundResult(boolean skipped, int distributed, int processed, int failed, int pending) {

    /**
     * 跳过结果
     *
     * @return 跳过结果
     */
    public static MdmEmpDispatchRoundResult skippedResult() {
        return new MdmEmpDispatchRoundResult(true, 0, 0, 0, 0);
    }
}
