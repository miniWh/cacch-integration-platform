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
     * 把不分发事件重置为待分发（人工重放）
     *
     * @param eventId 事件幂等键
     * @return 1 表示重置成功
     * @throws BizException 事件不存在或状态不允许重放
     */
    @PostMapping("/reopen")
    public Result<Integer> reopen(@RequestParam("eventId") String eventId) {
        log.info("【{}】人工重放事件, eventId={}", BIZ, eventId);
        int affected = mdmDeptEventDispatchManager.reopenIgnoredEvent(eventId);
        if (affected == 0) {
            throw new BizException(ResultCode.PARAM_INVALID, "事件不存在或状态不允许重放, eventId=" + eventId);
        }
        return Result.success(affected);
    }
}
