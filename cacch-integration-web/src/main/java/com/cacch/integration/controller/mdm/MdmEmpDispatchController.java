package com.cacch.integration.controller.mdm;

import com.cacch.integration.common.constant.mdm.MdmEmpDispatchLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.manager.mdm.api.IMdmEmpEventDispatchManager;
import com.cacch.integration.manager.mdm.model.MdmEmpDispatchRoundResult;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 人员变更事件分发 REST 接口
 *
 * <p>当前阶段只生成待人工核对的推送参数（{@code mdm_emp_event_delivery.request_body}），
 * 不调用企微接口；核对通过置 {@code PROCESSED} 并回写下游映射（userid = 工号），
 * 核对不通过置 {@code FAILED}（终态，人工重置为待核对后重新核对）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Validated
@RestController
@RequestMapping("/api/v1/mdm/emp-dispatch")
@RequiredArgsConstructor
public class MdmEmpDispatchController {

    private static final String BIZ = MdmEmpDispatchLogConstants.LOG_BIZ;

    private final IMdmEmpEventDispatchManager mdmEmpEventDispatchManager;

    /**
     * 执行一轮分发：生成投递明细并推送下游
     *
     * @param limit 本轮领取并处理的投递明细条数；不传时取配置的单轮上限
     * @return 本轮执行结果（分发事件条数、成功、失败、累计待投递条数；开关关闭或上一轮未结束时 skipped=true）
     */
    @PostMapping("/trigger")
    public Result<MdmEmpDispatchRoundResult> trigger(
            @RequestParam(value = "limit", required = false) @Min(value = 1, message = "limit 必须大于 0") Integer limit) {
        log.info("【{}】ESB 触发分发轮次, limit={}", BIZ, limit);
        return Result.success(mdmEmpEventDispatchManager.runOnce(limit));
    }

    /**
     * 人工核对通过
     *
     * @param deliveryId 投递明细 ID
     * @return 1
     * @throws BizException 明细不存在或状态不是待核对
     */
    @PostMapping("/confirm")
    public Result<Integer> confirm(@RequestParam("deliveryId") Long deliveryId) {
        log.info("【{}】人工核对通过请求, deliveryId={}", BIZ, deliveryId);
        if (!mdmEmpEventDispatchManager.confirmDelivery(deliveryId)) {
            throw new BizException(ResultCode.PARAM_INVALID, "投递明细不存在或状态不是待核对, deliveryId=" + deliveryId);
        }
        return Result.success(1);
    }

    /**
     * 人工核对不通过
     *
     * @param deliveryId 投递明细 ID
     * @param reason     不通过原因（缺省记为「人工核对不通过」）
     * @return 1
     * @throws BizException 明细不存在
     */
    @PostMapping("/reject")
    public Result<Integer> reject(@RequestParam("deliveryId") Long deliveryId,
                                  @RequestParam(value = "reason", required = false) String reason) {
        log.info("【{}】人工核对不通过请求, deliveryId={}, 原因={}", BIZ, deliveryId, reason);
        String detail = (reason == null || reason.isBlank()) ? "人工核对不通过" : reason;
        if (!mdmEmpEventDispatchManager.rejectDelivery(deliveryId, detail)) {
            throw new BizException(ResultCode.PARAM_INVALID, "投递明细不存在, deliveryId=" + deliveryId);
        }
        return Result.success(1);
    }

    /**
     * 人工恢复（两种模式二选一）
     *
     * <ul>
     *   <li>传 {@code empId}：把该人员核对不通过的明细重置为待核对</li>
     *   <li>只传 {@code eventId}：仅把 IGNORED 事件重置为 NEW（存量历史归档重放）</li>
     * </ul>
     *
     * @param eventId 事件幂等键（可选，empId 未传时生效）
     * @param empId   人员主档 ID（可选，优先级高于 eventId）
     * @return 影响行数
     * @throws BizException 两者都未传、或没有可恢复的数据
     */
    @PostMapping("/reopen")
    public Result<Integer> reopen(@RequestParam(value = "eventId", required = false) String eventId,
                                  @RequestParam(value = "empId", required = false) Long empId) {
        log.info("【{}】人工恢复请求, eventId={}, empId={}", BIZ, eventId, empId);
        int affected;
        if (empId != null) {
            affected = mdmEmpEventDispatchManager.requeueFailedByEmpId(empId);
        } else if (eventId != null && !eventId.isBlank()) {
            affected = mdmEmpEventDispatchManager.reopenIgnoredEvent(eventId);
        } else {
            throw new BizException(ResultCode.PARAM_INVALID, "eventId 和 empId 不能同时为空");
        }
        if (affected == 0) {
            throw new BizException(ResultCode.PARAM_INVALID, "未匹配到可恢复的数据, empId=" + empId + ", eventId=" + eventId);
        }
        return Result.success(affected);
    }
}
