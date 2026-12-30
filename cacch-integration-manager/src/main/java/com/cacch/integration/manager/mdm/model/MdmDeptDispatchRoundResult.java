package com.cacch.integration.manager.mdm.model;

import java.util.List;

/**
 * 部门事件分发单轮执行结果
 *
 * @param skipped             是否跳过本轮（开关关闭或上一轮尚未结束）
 * @param staleReset          保留字段，已取消超时回置，恒为 0
 * @param distributed         本轮分发的事件条数
 * @param claimed             本轮查询到的待投递明细条数
 * @param processed           投递成功条数（含预检命中跳过的明细）
 * @param retried             保留字段，已取消自动重试，恒为 0
 * @param failed              投递失败条数（终态，需人工恢复）
 * @param successDeptIds      本轮处理成功的部门 ID（投递成功与预检跳过）
 * @param failedDeptIds       本轮投递失败的部门 ID
 * @param notProcessedDeptIds 本轮已查询到但未执行的部门 ID（额度用尽或下游提交开关关闭）
 * @author hongfu_zhou@cacch.com
 */
public record MdmDeptDispatchRoundResult(boolean skipped, int staleReset, int distributed,
                                         int claimed, int processed, int retried, int failed,
                                         List<Long> successDeptIds, List<Long> failedDeptIds,
                                         List<Long> notProcessedDeptIds) {

    /**
     * 构造器兜底：部门 ID 列表不允许为 null
     */
    public MdmDeptDispatchRoundResult {
        successDeptIds = successDeptIds == null ? List.of() : List.copyOf(successDeptIds);
        failedDeptIds = failedDeptIds == null ? List.of() : List.copyOf(failedDeptIds);
        notProcessedDeptIds = notProcessedDeptIds == null ? List.of() : List.copyOf(notProcessedDeptIds);
    }

    /**
     * 跳过结果
     *
     * @return 跳过结果
     */
    public static MdmDeptDispatchRoundResult skippedResult() {
        return new MdmDeptDispatchRoundResult(true, 0, 0, 0, 0, 0, 0, List.of(), List.of(), List.of());
    }
}
