package com.cacch.integration.controller.mdm;

import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.manager.mdm.api.IMdmDeptEventDispatchManager;
import com.cacch.integration.manager.mdm.model.MdmDeptDispatchRoundResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 部门变更事件下游分发 REST 接口
 *
 * <p>由 ESB 定时调用触发单轮分发：超时回置 → 事件分发 → 按下游认领投递 → 状态推进。
 * 并发与重复调用由数据库 {@code FOR UPDATE SKIP LOCKED} 保证不重复投递。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/mdm/dept-dispatch")
@RequiredArgsConstructor
public class MdmDeptDispatchController {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    private final IMdmDeptEventDispatchManager mdmDeptEventDispatchManager;

    /**
     * 执行一轮事件分发与下游投递
     *
     * @return 本轮执行结果（超时回置、分发、认领、成功、待重试、业务失败条数；
     * 开关关闭时 skipped=true 且其余计数为 0）
     */
    @PostMapping("/trigger")
    public Result<MdmDeptDispatchRoundResult> trigger() {
        log.info("【{}】ESB 触发分发轮次", BIZ);
        return Result.success(mdmDeptEventDispatchManager.runOnce());
    }

    /**
     * 人工重放投递（两种模式二选一）
     *
     * <ul>
     *   <li>传 {@code deptId}：通用重放，清空该部门全链路状态（事件→投递→下游映射），下轮 trigger 从头分发；
     *       适用于 CREATE 没指定 id、target_ref 脏映射等场景</li>
     *   <li>只传 {@code eventId}：老模式，仅把 IGNORED 事件重置为 NEW（存量历史归档重放）</li>
     * </ul>
     *
     * @param eventId 事件幂等键（可选，deptId 未传时生效）
     * @param deptId  部门主档 ID（可选，优先级高于 eventId）
     * @return 影响行数
     * @throws BizException 两者都未传、或重放后无任何数据被重置
     */
    @PostMapping("/reopen")
    public Result<Integer> reopen(@RequestParam(value = "eventId", required = false) String eventId,
                                  @RequestParam(value = "deptId", required = false) Long deptId) {
        log.info("【{}】人工重放请求, eventId={}, deptId={}", BIZ, eventId, deptId);
        int affected;
        if (deptId != null) {
            affected = mdmDeptEventDispatchManager.replayByDeptId(deptId);
        } else if (eventId != null && !eventId.isBlank()) {
            affected = mdmDeptEventDispatchManager.reopenIgnoredEvent(eventId);
        } else {
            throw new BizException(ResultCode.PARAM_INVALID, "eventId 和 deptId 不能同时为空");
        }
        if (affected == 0) {
            throw new BizException(ResultCode.PARAM_INVALID, "未匹配到可重放的数据, deptId=" + deptId + ", eventId=" + eventId);
        }
        return Result.success(affected);
    }
}
