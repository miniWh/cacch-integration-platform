package com.cacch.integration.manager.mdm.api;

import com.cacch.integration.manager.mdm.model.MdmDeptDispatchRoundResult;

/**
 * 部门事件分发 Manager — 编排分发、认领、下游投递与状态推进
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmDeptEventDispatchManager {

    /**
     * 执行一轮分发与投递
     *
     * @param limit 本轮最多处理的投递明细条数；为 null 表示循环处理至待投递为空
     * @return 本轮执行结果
     */
    MdmDeptDispatchRoundResult runOnce(Integer limit);

    /**
     * 人工重放不分发事件
     *
     * @param eventId 事件幂等键
     * @return 1 表示重置成功
     */
    int reopenIgnoredEvent(String eventId);

    /**
     * 人工恢复：把指定部门投递失败的明细重置为待投递
     *
     * @param deptId 部门主档 ID
     * @return 重置为待投递的明细条数
     */
    int requeueFailedByDeptId(Long deptId);
}
