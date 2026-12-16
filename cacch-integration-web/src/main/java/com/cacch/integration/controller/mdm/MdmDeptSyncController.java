package com.cacch.integration.controller.mdm;

import com.cacch.integration.common.constant.mdm.MdmDeptLogConstants;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.manager.mdm.api.IMdmDeptSyncManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 部门主数据（MDM）iHR 部门同步 REST 接口
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/mdm/dept-sync")
@RequiredArgsConstructor
public class MdmDeptSyncController {

    private static final String BIZ = MdmDeptLogConstants.LOG_BIZ;

    private final IMdmDeptSyncManager mdmDeptSyncManager;

    /**
     * 触发一轮 iHR 部门全量同步（拉取 → 贴源 → 规范化 → 主档 → 事件 → 停用比对 → 核对）
     *
     * <p>内部互斥：上一轮仍在执行中时拒绝触发，返回 {@code REQUEST_CONFLICT}(40003)；
     * 拉取为空时跳过停用比对与一致性核对，本轮存在落库失败时同样跳过二者并推送企微告警（防误停用）。</p>
     *
     * @return 本轮同步结果（批次号 etlBatchNo + 逐部门落库统计 + 停用数 + 一致性核对明细；
     * 守卫跳过时停用数为 0、核对明细为 null）
     * @throws com.cacch.integration.common.exception.BizException 上一轮同步仍在执行中（40003）或
     *                                                             部门清单拉取失败（整轮终止）时抛出
     */
    @PostMapping("/trigger")
    public Result<IMdmDeptSyncManager.DeptSyncResult> trigger() {
        log.info("【{}】ESB 触发全量部门同步", BIZ);
        return Result.success(mdmDeptSyncManager.fullSync());
    }
}
