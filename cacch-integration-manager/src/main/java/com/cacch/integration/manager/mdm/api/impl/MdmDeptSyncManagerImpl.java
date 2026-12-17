package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.constant.mdm.MdmDeptLogConstants;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrDepartment;
import com.cacch.integration.manager.mdm.api.IMdmDeptSyncManager;
import com.cacch.integration.manager.mdm.support.AbstractMdmFullSyncManager;
import com.cacch.integration.manager.mdm.support.MdmDeptSyncAlerter;
import com.cacch.integration.manager.mdm.support.MdmSyncAlerter;
import com.cacch.integration.service.ihr.api.IIhrOrgService;
import com.cacch.integration.service.mdm.api.IMdmDeptIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 部门主数据（MDM）iHR 部门同步 Manager 实现
 *
 * <p>编排流程由 {@link AbstractMdmFullSyncManager} 固化（互斥、批次号、空清单守卫、逐条隔离落库、
 * 失败守卫、停用比对、一致性核对、汇总）；本类只绑定部门域的拉取与落库实现。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Service
@RequiredArgsConstructor
public class MdmDeptSyncManagerImpl
        extends AbstractMdmFullSyncManager<IhrDepartment, IMdmDeptIngestService.DeptVerifyResult, IMdmDeptSyncManager.DeptSyncResult>
        implements IMdmDeptSyncManager {

    /**
     * 部门同步 ETL 批次号前缀
     */
    private static final String BATCH_PREFIX = "DEPT";

    private final IIhrOrgService ihrOrgService;
    private final IMdmDeptIngestService mdmDeptIngestService;

    /**
     * 按具体实现类型注入：MdmSyncAlerter 存在部门/岗位/职级/职务等多个实现，避免同接口多 Bean 歧义
     */
    private final MdmDeptSyncAlerter mdmSyncAlerter;

    @Override
    protected MdmSyncAlerter alerter() {
        return mdmSyncAlerter;
    }

    @Override
    protected String bizName() {
        return MdmDeptLogConstants.LOG_BIZ;
    }

    @Override
    protected String batchPrefix() {
        return BATCH_PREFIX;
    }

    @Override
    protected List<IhrDepartment> fetchSource() {
        return ihrOrgService.fetchAllDepartments();
    }

    @Override
    protected String sourceUuid(IhrDepartment dept) {
        return dept.getUuid();
    }

    @Override
    protected MdmIngestResultEnum ingestOne(IhrDepartment dept, String rawJson, String etlBatchNo) {
        return mdmDeptIngestService.ingestOne(dept, rawJson, etlBatchNo);
    }

    @Override
    protected int disableMissing(Set<String> aliveDeptUuids, String etlBatchNo) {
        return mdmDeptIngestService.disableMissing(aliveDeptUuids, etlBatchNo);
    }

    /**
     * 轮末：引用回填 + 质量门禁复算，停发事件时告警人工处理
     *
     * <p>部门主档的上级部门 / 负责人以主数据侧 ID 引用，同批次父子部门乱序到达
     * 或负责人主档晚于部门建档时，需在整批落库后统一回填；质量异常（dqFlag=1）
     * 只停发变更事件、不影响主档与来源映射写入。</p>
     *
     * @param etlBatchNo ETL 批次号
     */
    @Override
    protected void afterIngest(String etlBatchNo) {
        IMdmDeptIngestService.DeptBackfillResult backfill = mdmDeptIngestService.backfillReferences(etlBatchNo);
        if (backfill.blockedCount() > 0) {
            alerter().alertPublishBlocked(etlBatchNo, "停发事件数=" + backfill.blockedCount() + ", 样例=" + backfill.blockedSample());
        }
    }

    @Override
    protected IMdmDeptIngestService.DeptVerifyResult verifyWithOds() {
        return mdmDeptIngestService.verifyWithOds();
    }

    @Override
    protected boolean isConsistent(IMdmDeptIngestService.DeptVerifyResult verify) {
        return verify.missingInMdm().isEmpty()
                && verify.missingInOds().isEmpty()
                && verify.mdmCount() == verify.odsCount();
    }

    @Override
    protected IMdmDeptSyncManager.DeptSyncResult buildResult(String etlBatchNo, BatchProcessResult<String> ingest,
                                                             int disabledCount, IMdmDeptIngestService.DeptVerifyResult verify) {
        return new IMdmDeptSyncManager.DeptSyncResult(etlBatchNo, ingest, disabledCount, verify);
    }
}
