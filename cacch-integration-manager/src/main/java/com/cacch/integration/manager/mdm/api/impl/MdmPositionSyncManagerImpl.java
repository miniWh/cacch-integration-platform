package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.constant.mdm.MdmPositionLogConstants;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrPosition;
import com.cacch.integration.manager.mdm.api.IMdmPositionSyncManager;
import com.cacch.integration.manager.mdm.support.AbstractMdmFullSyncManager;
import com.cacch.integration.manager.mdm.support.MdmPositionSyncAlerter;
import com.cacch.integration.manager.mdm.support.MdmSyncAlerter;
import com.cacch.integration.service.ihr.api.IIhrPositionSyncService;
import com.cacch.integration.service.mdm.api.IMdmPositionIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 岗位主数据全量同步 Manager
 *
 * <p>编排流程由 {@link AbstractMdmFullSyncManager} 固化（互斥、批次号、空清单守卫、逐条隔离落库、
 * 失败守卫、停用比对、一致性核对、汇总）；本类只绑定岗位域的拉取与落库实现。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Service
@RequiredArgsConstructor
public class MdmPositionSyncManagerImpl
        extends AbstractMdmFullSyncManager<IhrPosition, IMdmPositionIngestService.PositionVerifyResult, IMdmPositionSyncManager.PositionSyncResult>
        implements IMdmPositionSyncManager {

    /**
     * 岗位同步 ETL 批次号前缀
     */
    private static final String BATCH_PREFIX = "POS";

    private final IIhrPositionSyncService ihrPositionSyncService;
    private final IMdmPositionIngestService mdmPositionIngestService;

    /**
     * 按具体实现类型注入：MdmSyncAlerter 存在职级/职务/岗位等多个实现，避免同接口多 Bean 歧义
     */
    private final MdmPositionSyncAlerter mdmSyncAlerter;

    @Override
    protected MdmSyncAlerter alerter() {
        return mdmSyncAlerter;
    }

    @Override
    protected String bizName() {
        return MdmPositionLogConstants.LOG_BIZ;
    }

    @Override
    protected String batchPrefix() {
        return BATCH_PREFIX;
    }

    @Override
    protected List<IhrPosition> fetchSource() {
        return ihrPositionSyncService.fetchAllPositions();
    }

    @Override
    protected String sourceUuid(IhrPosition position) {
        return position.getId();
    }

    @Override
    protected MdmIngestResultEnum ingestOne(IhrPosition position, String rawJson, String etlBatchNo) {
        return mdmPositionIngestService.ingestOne(position, rawJson, etlBatchNo);
    }

    @Override
    protected int disableMissing(Set<String> alivePositionUuids, String etlBatchNo) {
        return mdmPositionIngestService.disableMissing(alivePositionUuids, etlBatchNo);
    }

    @Override
    protected IMdmPositionIngestService.PositionVerifyResult verifyWithOds() {
        return mdmPositionIngestService.verifyWithOds();
    }

    @Override
    protected boolean isConsistent(IMdmPositionIngestService.PositionVerifyResult verify) {
        return verify.missingInMdm().isEmpty()
                && verify.missingInOds().isEmpty()
                && verify.mdmCount() == verify.odsCount();
    }

    @Override
    protected IMdmPositionSyncManager.PositionSyncResult buildResult(String etlBatchNo, BatchProcessResult<String> ingest,
                                                                     int disabledCount, IMdmPositionIngestService.PositionVerifyResult verify) {
        return new IMdmPositionSyncManager.PositionSyncResult(etlBatchNo, ingest, disabledCount, verify);
    }
}
