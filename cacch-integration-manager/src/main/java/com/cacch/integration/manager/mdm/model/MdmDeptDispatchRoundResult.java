package com.cacch.integration.manager.mdm.model;

/**
 * 部门事件分发单轮执行结果
 *
 * @param skipped     是否跳过本轮（开关关闭或上一轮尚未结束）
 * @param staleReset  保留字段，已取消超时回置，恒为 0
 * @param distributed 本轮分发的事件条数
 * @param claimed     本轮查询到的待投递明细条数
 * @param processed   投递成功条数
 * @param retried     保留字段，已取消自动重试，恒为 0
 * @param failed      投递失败条数（终态，需人工恢复）
 * @author hongfu_zhou@cacch.com
 */
public record MdmDeptDispatchRoundResult(boolean skipped, int staleReset, int distributed,
                                         int claimed, int processed, int retried, int failed) {

    /**
     * 跳过结果
     *
     * @return 跳过结果
     */
    public static MdmDeptDispatchRoundResult skippedResult() {
        return new MdmDeptDispatchRoundResult(true, 0, 0, 0, 0, 0, 0);
    }
}
