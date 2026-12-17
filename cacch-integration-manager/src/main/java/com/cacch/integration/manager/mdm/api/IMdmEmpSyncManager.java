package com.cacch.integration.manager.mdm.api;

import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmEmpIncrementalSyncPhaseStatus;

/**
 * 人员主数据（MDM）iHR 人员同步 Manager 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmEmpSyncManager {

    /**
     * 全量拉取 iHR 员工并逐人落库（拉取 → 贴源 → 规范化 → 主档 → 任职 → 事件）
     *
     * <p>单员工处理失败不阻断其余员工（逐条隔离）；处理结果按
     * 成功 / 跳过（无变化、证件号缺失、响应无数据）/ 失败分类统计。
     * 本方法含 HTTP 调用，不持有数据库事务；事务边界在
     * {@code IMdmEmpIngestService.ingestOne} 单员工粒度内。</p>
     *
     * @return 批量处理结果（明细主体为 iHR staffId）
     * @throws com.cacch.integration.common.exception.BizException 员工 ID 清单拉取失败（整轮终止）时抛出
     */
    BatchProcessResult<String> pullAndIngest();

    /**
     * 增量同步编排 —— 先尝试 Pull 入队，再 Process 落库（两段互斥独立）
     *
     * @param limit Process 阶段单次认领上限，建议 500，有效范围 1～1000
     * @return Pull 与 Process 分段状态及统计
     * @throws com.cacch.integration.common.exception.BizException Process 互斥拒绝或整轮异常时抛出
     */
    IncrementalSyncResult runIncrementalSync(int limit);

    /**
     * Pull 阶段返回结果
     */
    record PullIncrementalResult(
            int addInserted,
            int addConflicted,
            int updateInserted,
            int updateConflicted,
            String pullBatchNo
    ) {
    }

    /**
     * 增量同步编排返回 —— ESB 单接口分段结果
     *
     * @param pullStatus    Pull 阶段状态
     * @param pull          Pull 成功时的入队统计；否则 null
     * @param pullError     Pull 失败/互斥原因；成功时为 null
     * @param processStatus Process 阶段状态（含 {@link MdmEmpIncrementalSyncPhaseStatus#PARTIAL_FAILURE}）
     * @param process       Process 落库统计
     * @param processError  预留；整轮 Process 失败时由异常返回，正常为 null
     */
    record IncrementalSyncResult(
            MdmEmpIncrementalSyncPhaseStatus pullStatus,
            PullIncrementalResult pull,
            String pullError,
            MdmEmpIncrementalSyncPhaseStatus processStatus,
            BatchProcessResult<String> process,
            String processError
    ) {
    }
}
