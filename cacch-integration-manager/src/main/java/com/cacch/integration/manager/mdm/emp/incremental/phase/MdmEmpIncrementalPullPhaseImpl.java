package com.cacch.integration.manager.mdm.emp.incremental.phase;

import com.cacch.integration.common.constant.ihr.IhrStaffConstants;
import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpLogConstants;
import com.cacch.integration.common.enums.mdm.MdmEmpIncrementalSyncPhaseStatus;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffModificationInfo;
import com.cacch.integration.manager.mdm.api.IMdmEmpSyncManager.PullIncrementalResult;
import com.cacch.integration.manager.mdm.emp.incremental.api.IMdmEmpIncrementalPullPhase;
import com.cacch.integration.manager.mdm.emp.incremental.model.IncrementalPullPhaseResult;
import com.cacch.integration.manager.mdm.emp.incremental.model.PullRunMode;
import com.cacch.integration.manager.mdm.emp.incremental.support.MdmEmpIncrementalSyncAlerter;
import com.cacch.integration.manager.mdm.emp.incremental.support.MdmEmpSyncExecutionGuard;
import com.cacch.integration.service.ihr.api.IIhrStaffService;
import com.cacch.integration.service.mdm.api.IMdmEmpIncrementalQueueService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 人员增量 Pull 阶段实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmEmpIncrementalPullPhaseImpl implements IMdmEmpIncrementalPullPhase {

    private static final String BIZ = MdmEmpLogConstants.LOG_BIZ;
    private static final String SOURCE_ADD = "ADD";
    private static final String SOURCE_UPDATE = "UPDATE";
    private static final String MUTEX_REJECT_REASON = "上一轮增量 Pull 仍在执行中，请勿重复触发";

    private final MdmEmpSyncExecutionGuard executionGuard;
    private final MdmEmpIncrementalSyncAlerter alerter;
    private final IIhrStaffService ihrStaffService;
    private final IMdmEmpIncrementalQueueService incrementalQueueService;

    @Override
    public IncrementalPullPhaseResult run(PullRunMode mode) {
        if (!executionGuard.tryAcquirePull()) {
            log.info("【{}】Pull增量触发被拒绝, reason={}", BIZ, MUTEX_REJECT_REASON);
            alerter.alertPullStage(MUTEX_REJECT_REASON, null);
            IncrementalPullPhaseResult outcome = IncrementalPullPhaseResult.rejectedMutex(MUTEX_REJECT_REASON);
            return failFastIfNeeded(mode, outcome);
        }
        try {
            PullIncrementalResult pullResult = executePullBody();
            return IncrementalPullPhaseResult.success(pullResult);
        } catch (Exception e) {
            alerter.alertPullStage(e.getMessage(), e);
            IncrementalPullPhaseResult outcome = IncrementalPullPhaseResult.failed(e.getMessage());
            return failFastIfNeeded(mode, outcome);
        } finally {
            executionGuard.releasePull();
        }
    }

    private IncrementalPullPhaseResult failFastIfNeeded(PullRunMode mode, IncrementalPullPhaseResult outcome) {
        if (mode == PullRunMode.FAIL_FAST && outcome.status() != MdmEmpIncrementalSyncPhaseStatus.SUCCESS) {
            throw new BizException(ResultCode.SYSTEM_ERROR, outcome.errorMessage());
        }
        return outcome;
    }

    private PullIncrementalResult executePullBody() {
        String pullBatchNo = MdmCommonConstants.buildPullBatchNo();
        LocalDate today = LocalDate.now();
        LocalDate yesterday = today.minusDays(1);
        log.info("【{}】开始本轮增量 Pull 入队, pullBatchNo={}, dates=[{}, {}]",
                BIZ, pullBatchNo, today, yesterday);

        AtomicInteger addInserted = new AtomicInteger();
        AtomicInteger addConflicted = new AtomicInteger();
        AtomicInteger updateInserted = new AtomicInteger();
        AtomicInteger updateConflicted = new AtomicInteger();

        CompletableFuture<Void> cfAdd = CompletableFuture.allOf(
                runAdditionsAsync(today, pullBatchNo, addInserted, addConflicted),
                runAdditionsAsync(yesterday, pullBatchNo, addInserted, addConflicted)
        );
        CompletableFuture<Void> cfUpdIn = CompletableFuture.allOf(
                runModificationsAsync(today, IhrStaffConstants.STAFF_STATUS_IN_SERVICE, pullBatchNo, updateInserted, updateConflicted),
                runModificationsAsync(yesterday, IhrStaffConstants.STAFF_STATUS_IN_SERVICE, pullBatchNo, updateInserted, updateConflicted)
        );
        CompletableFuture<Void> cfUpdQuit = CompletableFuture.allOf(
                runModificationsAsync(today, IhrStaffConstants.STAFF_STATUS_QUIT, pullBatchNo, updateInserted, updateConflicted),
                runModificationsAsync(yesterday, IhrStaffConstants.STAFF_STATUS_QUIT, pullBatchNo, updateInserted, updateConflicted)
        );

        CompletableFuture.allOf(cfAdd, cfUpdIn, cfUpdQuit).join();

        log.info("【{}】Pull 入队完成, pullBatchNo={}, 新增入队={}, 新增冲突={}, 变更入队={}, 变更冲突={}",
                BIZ, pullBatchNo, addInserted.get(), addConflicted.get(),
                updateInserted.get(), updateConflicted.get());
        return new PullIncrementalResult(addInserted.get(), addConflicted.get(),
                updateInserted.get(), updateConflicted.get(), pullBatchNo);
    }

    private CompletableFuture<Void> runAdditionsAsync(LocalDate date, String pullBatchNo,
                                                      AtomicInteger inserted, AtomicInteger conflicted) {
        return CompletableFuture.runAsync(() -> {
            List<String> staffIds = ihrStaffService.fetchAddedStaffIds(date);
            if (CollectionUtils.isEmpty(staffIds)) {
                log.info("【{}】additions 返回空, date={}, 跳过入队", BIZ, date);
                return;
            }
            int enqueued = 0;
            int conflict = 0;
            for (String staffId : staffIds) {
                if (incrementalQueueService.enqueueOne(staffId, SOURCE_ADD, 0L, pullBatchNo) > 0) {
                    enqueued++;
                } else {
                    conflict++;
                }
            }
            inserted.addAndGet(enqueued);
            conflicted.addAndGet(conflict);
            log.info("【{}】additions 入队完成, date={}, 入队={}, 冲突={}", BIZ, date, enqueued, conflict);
        });
    }

    private CompletableFuture<Void> runModificationsAsync(LocalDate date, String staffStatus, String pullBatchNo,
                                                          AtomicInteger inserted, AtomicInteger conflicted) {
        return CompletableFuture.runAsync(() -> {
            List<IhrStaffModificationInfo> mods = ihrStaffService.fetchModifications(date, staffStatus);
            if (CollectionUtils.isEmpty(mods)) {
                log.info("【{}】modifications 返回空, date={}, staffStatus={}, 跳过入队", BIZ, date, staffStatus);
                return;
            }
            int enqueued = 0;
            int conflict = 0;
            for (IhrStaffModificationInfo mod : mods) {
                long lastUpdate = mod.getLastUpdate() != null ? mod.getLastUpdate() : 0L;
                if (incrementalQueueService.enqueueOne(mod.getStaffId(), SOURCE_UPDATE, lastUpdate, pullBatchNo) > 0) {
                    enqueued++;
                } else {
                    conflict++;
                }
            }
            inserted.addAndGet(enqueued);
            conflicted.addAndGet(conflict);
            log.info("【{}】modifications 入队完成, date={}, staffStatus={}, 入队={}, 冲突={}",
                    BIZ, date, staffStatus, enqueued, conflict);
        });
    }
}