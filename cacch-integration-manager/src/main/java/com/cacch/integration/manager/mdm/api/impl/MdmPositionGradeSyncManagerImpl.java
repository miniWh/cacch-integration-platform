package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGrade;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGradeListResponse;
import com.cacch.integration.manager.mdm.api.IMdmPositionGradeSyncManager;
import com.cacch.integration.service.ihr.api.IIhrOrgService;
import com.cacch.integration.service.mdm.api.IMdmPositionGradeIngestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 职级主数据（MDM）iHR 职级同步 Manager 实现
 *
 * <p>fullSync 编排（含 HTTP 不持事务）：全量拉取（无分页）→ 逐职级 ingestOne
 * （单职级事务，逐条隔离失败；rowHash 未变化跳过）→ 停用比对（双守卫）→ ods/mdm 一致性核对。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmPositionGradeSyncManagerImpl implements IMdmPositionGradeSyncManager {

    private static final String BIZ = MdmPositionGradeLogConstants.LOG_BIZ;

    /**
     * 静态 ObjectMapper —— 仅用于 stg 贴源 rawJson 重建
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * 全量同步互斥标志（防重入）
     */
    private final AtomicBoolean running = new AtomicBoolean();

    private final IIhrOrgService ihrOrgService;
    private final IMdmPositionGradeIngestService mdmPositionGradeIngestService;

    @Override
    public GradeSyncResult fullSync() {
        if (!running.compareAndSet(false, true)) {
            log.info("【{}】全量触发被拒绝, reason=上一轮同步仍在执行中", BIZ);
            throw new BizException(ResultCode.REQUEST_CONFLICT, "上一轮职级全量同步仍在执行中，请勿重复触发");
        }
        try {
            return doFullSync();
        } finally {
            running.set(false);
        }
    }

    /**
     * 全量同步主体：拉取 → 逐职级落库 → 停用比对（守卫）→ 一致性核对
     *
     * @return 本轮同步结果（落库统计 + 停用数 + 一致性核对）
     */
    private GradeSyncResult doFullSync() {
        String etlBatchNo = MdmCommonConstants.buildEtlBatchNo("GRADE");
        log.info("【{}】开始本轮 iHR 职级全量同步, batchNo={}", BIZ, etlBatchNo);

        IhrPositionGradeListResponse response = ihrOrgService.listPositionGrades();
        List<IhrPositionGrade> grades = response == null ? null : response.getData();
        BatchProcessResult<String> result = new BatchProcessResult<>();
        if (CollectionUtils.isEmpty(grades)) {
            // 空清单可能是 iHR 异常返回，升级为 WARN 以便告警监控；语义仍为跳过停用与核对（防误停用全量）
            log.warn("【{}】iHR 返回职级清单为空, 本轮结束并跳过停用比对与核对, reason=需确认源系统是否存在职级数据, responseNull={}, batchNo={}",
                    BIZ, response == null, etlBatchNo);
            return new GradeSyncResult(etlBatchNo, result, 0, null);
        }

        Set<String> aliveUuids = new HashSet<>();
        for (IhrPositionGrade grade : grades) {
            String gradeUuid = grade.getId();
            if (!StringUtils.hasText(gradeUuid)) {
                log.info("【{}】职级 uuid 缺失, 跳过该职级, gradeName={}, batchNo={}", BIZ, grade.getPositionGradeName(), etlBatchNo);
                result.recordSkip("uuid-missing", "职级 uuid 缺失");
                continue;
            }
            aliveUuids.add(gradeUuid);
            try {
                // 清单接口无 per-grade 原文，重建单职级 JSON 作贴源留底
                String rawJson = MAPPER.writeValueAsString(grade);
                MdmIngestResultEnum ingestResult = mdmPositionGradeIngestService.ingestOne(grade, rawJson, etlBatchNo);
                switch (ingestResult) {
                    case INGESTED -> result.recordSuccess(gradeUuid);
                    case SKIPPED_UNCHANGED -> result.recordSkip(gradeUuid, ingestResult.getDesc());
                    default -> {
                        log.info("【{}】未知落库结果按跳过处理, ihrPositionGradeUuid={}, result={}", BIZ, gradeUuid, ingestResult);
                        result.recordSkip(gradeUuid, ingestResult.getDesc());
                    }
                }
            } catch (Exception e) {
                log.info("【{}】单职级处理终止, ihrPositionGradeUuid={}, batchNo={}, reason={}", BIZ, gradeUuid, etlBatchNo, e.getMessage());
                log.error("【{}】单职级落库失败, ihrPositionGradeUuid={}", BIZ, gradeUuid, e);
                result.recordFailure(gradeUuid, e.getMessage());
            }
        }

        // 停用比对与一致性核对（守卫：本轮存在落库失败时整体跳过，防个别职级失败被误判为已删除）
        int disabledCount = 0;
        IMdmPositionGradeIngestService.GradeVerifyResult verify = null;
        if (result.getFailureCount() > 0) {
            log.info("【{}】本轮存在失败职级, 跳过停用比对与一致性核对, reason=防误停用, 失败数={}, batchNo={}", BIZ, result.getFailureCount(), etlBatchNo);
        } else {
            disabledCount = mdmPositionGradeIngestService.disableMissing(aliveUuids, etlBatchNo);
            verify = mdmPositionGradeIngestService.verifyWithOds();
            if (!verify.missingInMdm().isEmpty() || !verify.missingInOds().isEmpty()
                    || verify.mdmCount() != verify.odsCount()) {
                log.warn("【{}】ods/mdm 一致性核对存在差异, mdmCount={}, odsCount={}, missingInMdm={}, missingInOds={}",
                        BIZ, verify.mdmCount(), verify.odsCount(), verify.missingInMdm(), verify.missingInOds());
            } else {
                log.info("【{}】ods/mdm 一致性核对通过, mdmCount={}, odsCount={}", BIZ, verify.mdmCount(), verify.odsCount());
            }
        }

        log.info("【{}】本轮全量同步完成, batchNo={}, 总数={}, 成功={}, 跳过={}, 失败={}, 停用数={}",
                BIZ, etlBatchNo, result.getTotalCount(), result.getSuccessCount(),
                result.getSkipCount(), result.getFailureCount(), disabledCount);
        return new GradeSyncResult(etlBatchNo, result, disabledCount, verify);
    }
}
