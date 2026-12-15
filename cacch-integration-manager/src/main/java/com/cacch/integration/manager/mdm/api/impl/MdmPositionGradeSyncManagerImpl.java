package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGrade;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGradeListResponse;
import com.cacch.integration.manager.mdm.api.IMdmPositionGradeSyncManager;
import com.cacch.integration.manager.mdm.support.AbstractMdmFullSyncManager;
import com.cacch.integration.manager.mdm.support.MdmPositionGradeSyncAlerter;
import com.cacch.integration.manager.mdm.support.MdmSyncAlerter;
import com.cacch.integration.service.ihr.api.IIhrOrgService;
import com.cacch.integration.service.mdm.api.IMdmPositionGradeIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 职级主数据全量同步 Manager
 *
 * <p>编排流程由 {@link AbstractMdmFullSyncManager} 固化（互斥、批次号、空清单守卫、逐条隔离落库、
 * 失败守卫、停用比对、一致性核对、汇总）；本类只绑定职级域的拉取与落库实现。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Service
@RequiredArgsConstructor
public class MdmPositionGradeSyncManagerImpl
        extends AbstractMdmFullSyncManager<IhrPositionGrade, IMdmPositionGradeIngestService.GradeVerifyResult, IMdmPositionGradeSyncManager.GradeSyncResult>
        implements IMdmPositionGradeSyncManager {

    /**
     * 职级同步 ETL 批次号前缀
     */
    private static final String BATCH_PREFIX = "GRADE";

    private final IIhrOrgService ihrOrgService;
    private final IMdmPositionGradeIngestService mdmPositionGradeIngestService;
    /**
     * 按具体实现类型注入：MdmSyncAlerter 存在职级/职务等多个实现，避免同接口多 Bean 歧义
     */
    private final MdmPositionGradeSyncAlerter mdmSyncAlerter;

    @Override
    protected MdmSyncAlerter alerter() {
        return mdmSyncAlerter;
    }

    @Override
    protected String bizName() {
        return MdmPositionGradeLogConstants.LOG_BIZ;
    }

    @Override
    protected String batchPrefix() {
        return BATCH_PREFIX;
    }

    @Override
    protected List<IhrPositionGrade> fetchSource() {
        IhrPositionGradeListResponse response = ihrOrgService.listPositionGrades();
        return response == null ? null : response.getData();
    }

    @Override
    protected String sourceUuid(IhrPositionGrade grade) {
        return grade.getId();
    }

    @Override
    protected MdmIngestResultEnum ingestOne(IhrPositionGrade grade, String rawJson, String etlBatchNo) {
        return mdmPositionGradeIngestService.ingestOne(grade, rawJson, etlBatchNo);
    }

    @Override
    protected int disableMissing(Set<String> aliveGradeUuids, String etlBatchNo) {
        return mdmPositionGradeIngestService.disableMissing(aliveGradeUuids, etlBatchNo);
    }

    @Override
    protected IMdmPositionGradeIngestService.GradeVerifyResult verifyWithOds() {
        return mdmPositionGradeIngestService.verifyWithOds();
    }

    @Override
    protected boolean isConsistent(IMdmPositionGradeIngestService.GradeVerifyResult verify) {
        return verify.missingInMdm().isEmpty()
                && verify.missingInOds().isEmpty()
                && verify.mdmCount() == verify.odsCount();
    }

    @Override
    protected IMdmPositionGradeSyncManager.GradeSyncResult buildResult(String etlBatchNo, BatchProcessResult<String> ingest,
                                                                       int disabledCount, IMdmPositionGradeIngestService.GradeVerifyResult verify) {
        return new IMdmPositionGradeSyncManager.GradeSyncResult(etlBatchNo, ingest, disabledCount, verify);
    }
}
