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
     * @return 本轮执行结果
     */
    MdmDeptDispatchRoundResult runOnce();

    /**
     * 人工重放不分发事件
     *
     * @param eventId 事件幂等键
     * @return 1 表示重置成功
     */
    int reopenIgnoredEvent(String eventId);

    /**
     * 通用重放：按部门主档全链路清空投递状态（事件→投递→下游映射）
     *
     * @param deptId 部门主档 ID
     * @return 三层重置的影响行数之和
     */
    int replayByDeptId(Long deptId);
}
