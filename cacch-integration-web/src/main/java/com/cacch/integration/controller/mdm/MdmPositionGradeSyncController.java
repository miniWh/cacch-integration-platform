package com.cacch.integration.controller.mdm;

import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.manager.mdm.api.IMdmPositionGradeSyncManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 职级主数据（MDM）iHR 职级同步 REST 接口
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/mdm/position-grade-sync")
@RequiredArgsConstructor
public class MdmPositionGradeSyncController {

    private static final String BIZ = MdmPositionGradeLogConstants.LOG_BIZ;

    private final IMdmPositionGradeSyncManager mdmPositionGradeSyncManager;

    /**
     * 触发一轮 iHR 职级全量同步（拉取 → 贴源 → 规范化 → 主档 → 事件 → 停用比对 → 核对）
     *
     * <p>仅发生变化的职级落库（rowHash 未变化的职级幂等跳过）；
     * 内部互斥：上一轮仍在执行中时拒绝触发（返回 40003 请求冲突）；
     * 停用比对在拉取为空或存在失败时自动跳过（防误停用）。</p>
     *
     * @return 本轮同步结果（etlBatchNo / totalCount / successCount / skipCount / failureCount /
     * disabledCount / 一致性核对明细）
     */
    @PostMapping("/trigger")
    public Result<IMdmPositionGradeSyncManager.GradeSyncResult> trigger() {
        log.info("【{}】触发全量职级同步", BIZ);
        return Result.success(mdmPositionGradeSyncManager.fullSync());
    }
}
