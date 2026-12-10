package com.cacch.integration.manager.heart.api;

import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.exception.BizException;

/**
 * Heart 订单提交 Manager 接口
 *
 * <p>扫描「待建订单」在线表格，将已确认的订单落库、补全 CRM 字段并建单。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartOrderCommitManager {

    /**
     * 提交「待建订单」在线表格中的订单（由外部定时任务调用）
     *
     * <p>全部明细行均为「已确认」或「建单处理」的 PO：落库 → 认领 → 补全 CRM 字段 → 调用新增合同接口 →
     * 回写「订单状态」「失败原因」「建单时间」；全部明细行均为「已建单」的 PO：搬移到「已建订单」子表后，
     * 从「待建订单」物理删除。其余状态的 PO 跳过，单条失败不影响其余订单。</p>
     *
     * @return 批量提交结果（整体状态、汇总计数、单条明细）
     * @throws BizException 在线表格未配置、子表不存在或读取失败
     */
    HeartOrderBatchSubmitResult commitOrder();
}
