package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.dto.batch.BatchProcessResult;

/**
 * MDM 全量同步告警能力接口
 *
 * <p>由 {@link AbstractMdmFullSyncManager} 在关键节点调用，隔离模板与具体告警通道。
 * 实现类必须自行兜底异常（发送失败仅记日志），不得向模板抛出异常，避免改变同步主流程语义。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface MdmSyncAlerter {

    /**
     * 源系统拉取失败（整轮同步终止）
     *
     * @param etlBatchNo ETL 批次号
     * @param error      拉取异常
     */
    void alertSourceFetchFailure(String etlBatchNo, Throwable error);

    /**
     * 单条落库存在失败（聚合一条，不逐条推送）
     *
     * @param etlBatchNo ETL 批次号
     * @param result     逐条落库统计
     */
    void alertIngestFailure(String etlBatchNo, BatchProcessResult<String> result);

    /**
     * 停用比对失败
     *
     * @param etlBatchNo ETL 批次号
     * @param error      执行异常
     */
    void alertDisableMissingFailure(String etlBatchNo, Throwable error);

    /**
     * 一致性核对执行失败
     *
     * @param etlBatchNo ETL 批次号
     * @param error      执行异常
     */
    void alertVerifyWithOdsFailure(String etlBatchNo, Throwable error);

    /**
     * 一致性核对存在差异
     *
     * @param etlBatchNo    ETL 批次号
     * @param verifySummary 核对结果摘要
     */
    void alertVerifyMismatch(String etlBatchNo, String verifySummary);

    /**
     * 数据质量问题导致变更事件停发（轮末汇总，等待人工修正）
     *
     * @param etlBatchNo     ETL 批次号
     * @param blockedSummary 停发数量与明细样例摘要
     */
    void alertPublishBlocked(String etlBatchNo, String blockedSummary);

    /**
     * 轮末引用回填 / 质量门禁复算失败
     *
     * @param etlBatchNo ETL 批次号
     * @param error      执行异常
     */
    void alertBackfillFailure(String etlBatchNo, Throwable error);
}
