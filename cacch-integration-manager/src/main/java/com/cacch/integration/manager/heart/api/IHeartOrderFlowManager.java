package com.cacch.integration.manager.heart.api;

import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import com.cacch.integration.common.dto.heart.HeartSheetLayout;
import com.cacch.integration.common.exception.BizException;

import java.time.LocalDateTime;

/**
 * Heart 客户 PO 订单流程编排 Manager 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartOrderFlowManager {

    /**
     * 触发一次 Heart 订单流程推进
     *
     * <p>单轮最多处理 {@code HeartOrderConstants.SUBMIT_MAX_PER_ROUND} 条待处理 PO，
     * 单条失败不影响其余记录。开始/结束时间仅作用于邮件拉取入库，为空时取当天。</p>
     *
     * @param startTime 邮件拉取开始时间，可为空
     * @param endTime   邮件拉取结束时间，可为空
     * @return 批量流程结果（整体状态、汇总计数、单条明细）
     * @throws BizException 取号失败（INTEGRATION_ERROR）或回写失败（SYSTEM_ERROR）
     */
    HeartOrderBatchSubmitResult submitOrder(LocalDateTime startTime, LocalDateTime endTime);

    /**
     * 仅触发邮件拉取入库（不解析、不建单）
     *
     * @param startTime 拉取开始时间，可为空
     * @param endTime   拉取结束时间，可为空
     * @return 邮件拉取入库结果
     */
    HeartMailPullResult triggerMailPull(LocalDateTime startTime, LocalDateTime endTime);

    /**
     * 仅触发待处理邮件解析（不拉取、不建单）
     *
     * @param maxPerRound 单批最多解析邮件数，为空或小于等于 0 时取默认值
     * @return 邮件解析落库结果
     */
    HeartPoParseRoundResult triggerMailParse(Integer maxPerRound);

    /**
     * 查看「待建订单」在线表格布局（联调用，只读不写表）
     *
     * @return 子表行列数、表头列名与最后非空行
     * @throws BizException 在线表格未配置、子表不存在或读取失败
     */
    HeartSheetLayout viewPendingOrderSheetLayout();
}
