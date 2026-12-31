package com.cacch.integration.manager.mdm.api;

import com.cacch.integration.manager.mdm.model.MdmEmpDispatchRoundResult;

/**
 * 人员事件分发 Manager — 编排待分发事件生成明细、人工核对状态流转与失败告警
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmEmpEventDispatchManager {

    /**
     * 执行一轮分发：生成投递明细并推送下游
     *
     * @param limit 本轮领取并处理的投递明细条数；为 null 时取配置的单轮上限
     * @return 本轮执行结果
     */
    MdmEmpDispatchRoundResult runOnce(Integer limit);

    /**
     * 人工核对通过：回写下游映射（userid = 工号）并置为已核对
     *
     * @param deliveryId 投递明细 ID
     * @return true 表示核对通过已落库；明细不存在或状态不是待核对时返回 false
     */
    boolean confirmDelivery(Long deliveryId);

    /**
     * 人工核对不通过：置为失败并记录原因
     *
     * @param deliveryId 投递明细 ID
     * @param reason     不通过原因
     * @return true 表示已落库；明细不存在时返回 false
     */
    boolean rejectDelivery(Long deliveryId, String reason);

    /**
     * 人工重放不分发事件（IGNORED → NEW）
     *
     * @param eventId 事件幂等键
     * @return 影响行数，1 表示重置成功
     */
    int reopenIgnoredEvent(String eventId);

    /**
     * 人工恢复：把指定人员核对不通过的明细重置为待核对
     *
     * @param empId 人员主档 ID
     * @return 重置条数
     */
    int requeueFailedByEmpId(Long empId);
}
