package com.cacch.integration.manager.mdm.model;

/**
 * 部门事件分发单轮执行结果
 *
 * @param skipped     是否因开关关闭而跳过
 * @param staleReset  超时回置条数
 * @param distributed 本轮分发的事件条数
 * @param claimed     本轮认领的投递明细条数
 * @param processed   成功条数
 * @param retried     可重试失败条数
 * @param failed      业务性失败条数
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
