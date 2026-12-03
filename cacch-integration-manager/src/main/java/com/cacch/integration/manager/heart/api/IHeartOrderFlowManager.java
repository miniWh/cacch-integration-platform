package com.cacch.integration.manager.heart.api;

import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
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
     * 临时测试：解析本地固定样本 PDF 并执行规则校验（不拉邮件、不提交 CRM、不推进状态）
     *
     * <p>仅验证「AI 解析 + 入库 + 校验」链路，多次调用按 PO 号覆盖数据。后续数据完善后应删除。</p>
     *
     * @return 单条批量结果，{@code status} 为 {@code SUCCESS} 表示校验通过、{@code FAILED} 表示存在阻断原因
     */
    HeartOrderBatchSubmitResult testParse();
}
