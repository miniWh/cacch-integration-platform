package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.config.mdm.MdmDeptDispatchProperties;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.manager.mdm.api.IMdmDeptEventDispatchManager;
import com.cacch.integration.manager.mdm.model.MdmDeptDispatchRoundResult;
import com.cacch.integration.manager.mdm.support.IDeptEventTargetHandler;
import com.cacch.integration.manager.mdm.support.MdmDeptDispatchAlerter;
import com.cacch.integration.manager.mdm.support.model.TargetDispatchResult;
import com.cacch.integration.service.mdm.api.IMdmDeptEventDispatchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 部门事件分发 Manager 实现
 *
 * <p>一轮流程：事件分发 → 按下游查询待投递 → 逐条执行 → 状态推进与失败告警。
 * 投递明细只有待投递 / 成功 / 失败三态，失败一次即终态不自动重试；
 * 轮次互斥用应用内锁保证同一实例不重叠执行。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
public class MdmDeptEventDispatchManagerImpl implements IMdmDeptEventDispatchManager {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    /**
     * 轮次互斥锁：避免 ESB 重复触发或上一轮未结束时重叠执行导致重复投递
     */
    private final ReentrantLock roundLock = new ReentrantLock();

    private final IMdmDeptEventDispatchService mdmDeptEventDispatchService;

    private final MdmDeptDispatchProperties properties;

    private final MdmDeptDispatchAlerter alerter;

    private final Map<String, IDeptEventTargetHandler> handlerMap;

    public MdmDeptEventDispatchManagerImpl(IMdmDeptEventDispatchService mdmDeptEventDispatchService,
                                           MdmDeptDispatchProperties properties,
                                           MdmDeptDispatchAlerter alerter,
                                           List<IDeptEventTargetHandler> handlers) {
        this.mdmDeptEventDispatchService = mdmDeptEventDispatchService;
        this.properties = properties;
        this.alerter = alerter;
        this.handlerMap = handlers.stream().collect(Collectors.toMap(IDeptEventTargetHandler::targetSysCode, Function.identity()));
    }

    @Override
    public MdmDeptDispatchRoundResult runOnce(Integer limit) {
        if (!properties.isEnabled()) {
            log.info("【{}】分发跳过, reason=开关关闭", BIZ);
            return MdmDeptDispatchRoundResult.skippedResult();
        }
        if (!roundLock.tryLock()) {
            log.info("【{}】分发跳过, reason=上一轮尚未结束", BIZ);
            return MdmDeptDispatchRoundResult.skippedResult();
        }
        try {
            boolean fullScan = limit == null;
            int remaining = fullScan ? MdmDeptDispatchConstants.MAX_ITEMS_PER_TRIGGER : Math.max(1, limit);
            int distributed = 0;
            int claimed = 0;
            int processed = 0;
            int failed = 0;
            int precheckSkipped = 0;
            Set<Long> successDeptIds = new LinkedHashSet<>();
            Set<Long> failedDeptIds = new LinkedHashSet<>();
            Set<Long> notProcessedDeptIds = new LinkedHashSet<>();
            int handled;
            do {
                handled = 0;
                int quota = Math.min(properties.getBatchSize(), remaining);
                if (quota <= 0) {
                    break;
                }
                distributed += mdmDeptEventDispatchService.dispatchPendingEvents(quota);
                for (String target : properties.getTargets()) {
                    IDeptEventTargetHandler handler = handlerMap.get(target);
                    if (handler == null) {
                        log.warn("【{}】下游处理器未实现, 下游={}, 已跳过", BIZ, target);
                        continue;
                    }
                    List<MdmDeptEventDeliveryDO> batch = mdmDeptEventDispatchService.findPendingBatch(target, quota);
                    if (batch.isEmpty()) {
                        logPendingBatch(target, batch);
                        continue;
                    }
                    // TODO(临时预检) 部门数据修复完成后删除预检调用与 precheckSkipped 统计
                    int pendingBeforePrecheck = batch.size();
                    Set<Long> beforePrecheckDeptIds = batch.stream()
                            .map(MdmDeptEventDeliveryDO::getDeptId).collect(Collectors.toSet());
                    batch = handler.precheck(batch);
                    int skipped = pendingBeforePrecheck - batch.size();
                    if (skipped > 0) {
                        Set<Long> skippedDeptIds = new LinkedHashSet<>(beforePrecheckDeptIds);
                        batch.forEach(delivery -> skippedDeptIds.remove(delivery.getDeptId()));
                        successDeptIds.addAll(skippedDeptIds);
                        precheckSkipped += skipped;
                        processed += skipped;
                        handled += skipped;
                        remaining -= skipped;
                    }
                    if (MdmDeptDispatchConstants.TARGET_SYS_WECOM.equals(target) && !properties.isWeComEnabled()) {
                        batch.forEach(delivery -> notProcessedDeptIds.add(delivery.getDeptId()));
                        log.info("【{}】下游提交跳过, 下游={}, reason=企微提交开关关闭, 明细保持待投递, 未处理={}",
                                BIZ, target, batch.size());
                        continue;
                    }
                    logPendingBatch(target, batch);
                    for (MdmDeptEventDeliveryDO delivery : batch) {
                        claimed++;
                        handled++;
                        remaining--;
                        MdmDeptDO dept = mdmDeptEventDispatchService.findDept(delivery.getDeptId());
                        TargetDispatchResult result = execute(handler, dept, delivery);
                        if (result.success()) {
                            mdmDeptEventDispatchService.markProcessed(delivery.getId());
                            processed++;
                            successDeptIds.add(delivery.getDeptId());
                            continue;
                        }
                        mdmDeptEventDispatchService.markFailure(delivery.getId(), result.error());
                        failed++;
                        failedDeptIds.add(delivery.getDeptId());
                        alert(delivery, dept, result);
                    }
                    if (remaining <= 0) {
                        mdmDeptEventDispatchService.findPendingBatch(target, properties.getBatchSize())
                                .forEach(delivery -> notProcessedDeptIds.add(delivery.getDeptId()));
                    }
                }
            } while (fullScan && remaining > 0 && handled > 0);
            log.info("【{}】分发轮次完成, 分发事件={}, 待投递={}, 成功={}, 失败={}, 预检跳过={}, 未处理={}",
                    BIZ, distributed, claimed, processed, failed, precheckSkipped, notProcessedDeptIds.size());
            log.info("【{}】本轮部门明细, 成功={}, 失败={}, 未处理={}",
                    BIZ, successDeptIds, failedDeptIds, notProcessedDeptIds);
            return new MdmDeptDispatchRoundResult(false, 0, distributed, claimed, processed, 0, failed,
                    new ArrayList<>(successDeptIds), new ArrayList<>(failedDeptIds),
                    new ArrayList<>(notProcessedDeptIds));
        } finally {
            roundLock.unlock();
        }
    }

    @Override
    public int reopenIgnoredEvent(String eventId) {
        return mdmDeptEventDispatchService.reopenIgnoredEvent(eventId);
    }

    @Override
    public int requeueFailedByDeptId(Long deptId) {
        return mdmDeptEventDispatchService.requeueFailedByDeptId(deptId);
    }

    /**
     * 一次性打印本轮待投递明细的执行顺序（企微接口参数在逐条执行时打印）
     *
     * <p>输出顺序与查询 SQL 的排序一致：事件类型
     * CREATE &gt; UPDATE &gt; DISABLE，再按部门层级、创建时间。</p>
     *
     * @param target 下游系统编码
     * @param batch  本轮待投递明细
     */
    private void logPendingBatch(String target, List<MdmDeptEventDeliveryDO> batch) {
        if (batch.isEmpty()) {
            log.info("【{}】本轮无待投递明细, 下游={}", BIZ, target);
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append("本轮待投递明细（顺序即执行顺序）, 下游=").append(target)
                .append(", 条数=").append(batch.size()).append(System.lineSeparator());
        int index = 1;
        for (MdmDeptEventDeliveryDO delivery : batch) {
            builder.append("  #").append(index++)
                    .append(" deliveryId=").append(delivery.getId())
                    .append(", deptId=").append(delivery.getDeptId())
                    .append(", eventType=").append(delivery.getEventType())
                    .append(", retryCount=").append(delivery.getRetryCount())
                    .append(System.lineSeparator());
        }
        log.info("【{}】{}", BIZ, builder);
    }

    /**
     * 执行单条投递，兜底未预期异常
     *
     * @param handler  下游处理器
     * @param dept     部门主档；为空表示主档已物理不存在
     * @param delivery 投递明细
     * @return 处理结果
     */
    private TargetDispatchResult execute(IDeptEventTargetHandler handler, MdmDeptDO dept,
                                         MdmDeptEventDeliveryDO delivery) {
        if (dept == null) {
            log.info("【{}】投递终止, deliveryId={}, deptId={}, reason=部门主档不存在, 视为已同步", BIZ, delivery.getId(), delivery.getDeptId());
            return TargetDispatchResult.ok();
        }
        try {
            return handler.dispatch(dept, delivery);
        } catch (Exception e) {
            log.error("【{}】投递异常, deliveryId={}, deptId={}, 下游={}", BIZ, delivery.getId(), delivery.getDeptId(), handler.targetSysCode(), e);
            return TargetDispatchResult.retry("投递异常: " + e.getMessage());
        }
    }

    /**
     * 发送失败告警，按最小间隔在库内去重
     *
     * @param delivery 投递明细
     * @param dept     部门主档
     * @param result   处理结果
     */
    private void alert(MdmDeptEventDeliveryDO delivery, MdmDeptDO dept, TargetDispatchResult result) {
        if (!mdmDeptEventDispatchService.tryMarkAlerted(delivery.getId(), properties.getAlertIntervalMinutes())) {
            log.info("【{}】失败告警已去重, deliveryId={}, 间隔分钟={}", BIZ, delivery.getId(), properties.getAlertIntervalMinutes());
            return;
        }
        alerter.alertDeliveryFailure(delivery, dept == null ? null : dept.getDeptName(), result.error());
    }
}
