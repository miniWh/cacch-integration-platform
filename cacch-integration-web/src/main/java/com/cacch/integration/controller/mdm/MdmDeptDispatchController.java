package com.cacch.integration.controller.mdm;

import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.manager.mdm.api.IMdmDeptEventDispatchManager;
import com.cacch.integration.manager.mdm.model.MdmDeptDispatchRoundResult;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 部门变更事件下游分发 REST 接口
 *
 * <p>由 ESB 定时调用触发单轮分发：事件分发 → 查询待投递 → 逐条执行 → 状态推进。
 * 同一实例内的轮次重叠由应用内锁互斥；投递失败一次即终态，需人工核实后重置为待投递。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Validated
@RestController
@RequestMapping("/api/v1/mdm/dept-dispatch")
@RequiredArgsConstructor
public class MdmDeptDispatchController {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    private final IMdmDeptEventDispatchManager mdmDeptEventDispatchManager;

    /**
     * 执行一轮事件分发与下游投递
     *
     * @param limit 本轮最多处理的投递明细条数；不传表示循环处理至待投递为空（上限 5000 条）
     * @return 本轮执行结果（分发、待投递、成功、失败条数，以及成功 / 失败 / 未处理的部门 ID）
     */
    @PostMapping("/trigger")
    public Result<MdmDeptDispatchRoundResult> trigger(
            @RequestParam(value = "limit", required = false) @Min(value = 1, message = "limit 必须大于 0") Integer limit) {
        log.info("【{}】ESB 触发分发轮次, limit={}", BIZ, limit);
        return Result.success(mdmDeptEventDispatchManager.runOnce(limit));
    }

    /**
     * 人工恢复投递（两种模式二选一）
     *
     * <ul>
     *   <li>传 {@code deptId}：把该部门投递失败的明细重置为待投递，下轮 trigger 重新执行；
     *       投递记录与下游映射均保留，不做清理</li>
     *   <li>只传 {@code eventId}：仅把 IGNORED 事件重置为 NEW（存量历史归档重放）</li>
     * </ul>
     *
     * @param eventId 事件幂等键（可选，deptId 未传时生效）
     * @param deptId  部门主档 ID（可选，优先级高于 eventId）
     * @return 影响行数
     * @throws BizException 两者都未传、或没有可恢复的数据
     */
    @PostMapping("/reopen")
    public Result<Integer> reopen(@RequestParam(value = "eventId", required = false) String eventId,
                                  @RequestParam(value = "deptId", required = false) Long deptId) {
        log.info("【{}】人工恢复请求, eventId={}, deptId={}", BIZ, eventId, deptId);
        int affected;
        if (deptId != null) {
            affected = mdmDeptEventDispatchManager.requeueFailedByDeptId(deptId);
        } else if (eventId != null && !eventId.isBlank()) {
            affected = mdmDeptEventDispatchManager.reopenIgnoredEvent(eventId);
        } else {
            throw new BizException(ResultCode.PARAM_INVALID, "eventId 和 deptId 不能同时为空");
        }
        if (affected == 0) {
            throw new BizException(ResultCode.PARAM_INVALID, "未匹配到可恢复的数据, deptId=" + deptId + ", eventId=" + eventId);
        }
        return Result.success(affected);
    }
}
