package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.constant.mdm.MdmJobTitleLogConstants;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrJobTitle;
import com.cacch.integration.integration.ihr.client.dto.IhrJobTitleListResponse;
import com.cacch.integration.manager.mdm.api.IMdmJobTitleSyncManager;
import com.cacch.integration.manager.mdm.support.AbstractMdmFullSyncManager;
import com.cacch.integration.manager.mdm.support.MdmJobTitleSyncAlerter;
import com.cacch.integration.manager.mdm.support.MdmSyncAlerter;
import com.cacch.integration.service.ihr.api.IIhrOrgService;
import com.cacch.integration.service.mdm.api.IMdmJobTitleIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 职务主数据全量同步 Manager
 *
 * <p>编排流程由 {@link AbstractMdmFullSyncManager} 固化（互斥、批次号、空清单守卫、逐条隔离落库、
 * 失败守卫、停用比对、一致性核对、汇总）；本类只绑定职务域的拉取与落库实现。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Service
@RequiredArgsConstructor
public class MdmJobTitleSyncManagerImpl
        extends AbstractMdmFullSyncManager<IhrJobTitle, IMdmJobTitleIngestService.JobTitleVerifyResult, IMdmJobTitleSyncManager.JobTitleSyncResult>
        implements IMdmJobTitleSyncManager {

    /**
     * 职务同步 ETL 批次号前缀
     */
    private static final String BATCH_PREFIX = "JOBTITLE";

    private final IIhrOrgService ihrOrgService;
    private final IMdmJobTitleIngestService mdmJobTitleIngestService;
    private final MdmJobTitleSyncAlerter mdmJobTitleSyncAlerter;

    @Override
    protected MdmSyncAlerter alerter() {
        return mdmJobTitleSyncAlerter;
    }

    @Override
    protected String bizName() {
        return MdmJobTitleLogConstants.LOG_BIZ;
    }

    @Override
    protected String batchPrefix() {
        return BATCH_PREFIX;
    }

    @Override
    protected List<IhrJobTitle> fetchSource() {
        IhrJobTitleListResponse response = ihrOrgService.listJobTitles();
        return response == null ? null : response.getData();
    }

    @Override
    protected String sourceUuid(IhrJobTitle jobTitle) {
        return jobTitle.getId();
    }

    @Override
    protected MdmIngestResultEnum ingestOne(IhrJobTitle jobTitle, String rawJson, String etlBatchNo) {
        return mdmJobTitleIngestService.ingestOne(jobTitle, rawJson, etlBatchNo);
    }

    @Override
    protected int disableMissing(Set<String> aliveJobTitleUuids, String etlBatchNo) {
        return mdmJobTitleIngestService.disableMissing(aliveJobTitleUuids, etlBatchNo);
    }

    @Override
    protected IMdmJobTitleIngestService.JobTitleVerifyResult verifyWithOds() {
        return mdmJobTitleIngestService.verifyWithOds();
    }

    @Override
    protected boolean isConsistent(IMdmJobTitleIngestService.JobTitleVerifyResult verify) {
        return verify.missingInMdm().isEmpty()
                && verify.missingInOds().isEmpty()
                && verify.mdmCount() == verify.odsCount();
    }

    @Override
    protected IMdmJobTitleSyncManager.JobTitleSyncResult buildResult(String etlBatchNo, BatchProcessResult<String> ingest,
                                                                     int disabledCount, IMdmJobTitleIngestService.JobTitleVerifyResult verify) {
        return new IMdmJobTitleSyncManager.JobTitleSyncResult(etlBatchNo, ingest, disabledCount, verify);
    }
}
