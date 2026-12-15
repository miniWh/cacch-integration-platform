package com.cacch.integration.manager.mdm.api;

import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.service.mdm.api.IMdmPositionGradeIngestService;

/**
 * 职级主数据（MDM）iHR 职级同步 Manager 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmPositionGradeSyncManager {

    /**
     * 全量拉取 iHR 职级并逐职级落库（拉取 → 贴源 → 规范化 → 主档 → 事件 → 停用比对 → 核对）
     *
     * <p>单职级处理失败不阻断其余职级（逐条隔离）；处理结果按
     * 成功 / 跳过（无变化）/ 失败分类统计——未变化职级经 rowHash 幂等短路跳过，
     * 仅发生变化的职级落库。本方法含 HTTP 调用，不持有数据库事务；
     * 事务边界在 {@code IMdmPositionGradeIngestService.ingestOne} 单职级粒度内。</p>
     *
     * <p>停用比对双守卫：拉取结果为空（防 iHR 异常返回空导致误停用全量）或
     * 本轮存在落库失败（防个别职级失败被误判为已删除）时跳过比对。</p>
     *
     * @return 本轮同步结果（批次号 + 落库统计 + 停用数 + 一致性核对）
     * @throws com.cacch.integration.common.exception.BizException 上一轮同步仍在执行中（互斥拒绝）或职级清单拉取失败（整轮终止）时抛出
     */
    GradeSyncResult fullSync();

    /**
     * 全量同步结果
     *
     * @param etlBatchNo    本轮 ETL 批次号（用于关联 stg_ihr_position_grade 与运行日志）
     * @param ingest        逐职级落库统计（明细主体为 iHR 职级 uuid）
     * @param disabledCount 停用比对实际停用的职级数（比对被守卫跳过时为 0）
     * @param verify        mdm_position_grade 与 ods_ihr_position_grade 一致性核对结果（比对被守卫跳过时为 null）
     */
    record GradeSyncResult(
            String etlBatchNo,
            BatchProcessResult<String> ingest,
            int disabledCount,
            IMdmPositionGradeIngestService.GradeVerifyResult verify
    ) {
    }
}
