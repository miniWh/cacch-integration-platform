package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.config.mdm.MdmEventDispatchProperties;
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

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 部门事件分发 Manager 实现
 *
 * <p>一轮流程：超时回置 → 事件分发 → 按下游认领投递 → 状态推进与失败告警。
 * 认领与状态更新在各自事务内完成，三方 HTTP 调用不占用数据库事务。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
public class MdmDeptEventDispatchManagerImpl implements IMdmDeptEventDispatchManager {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    private final IMdmDeptEventDispatchService mdmDeptEventDispatchService;

    private final MdmEventDispatchProperties properties;

    private final MdmDeptDispatchAlerter alerter;

    private final Map<String, IDeptEventTargetHandler> handlerMap;

    public MdmDeptEventDispatchManagerImpl(IMdmDeptEventDispatchService mdmDeptEventDispatchService,
                                           MdmEventDispatchProperties properties,
                                           MdmDeptDispatchAlerter alerter,
                                           List<IDeptEventTargetHandler> handlers) {
        this.mdmDeptEventDispatchService = mdmDeptEventDispatchService;
        this.properties = properties;
        this.alerter = alerter;
        this.handlerMap = handlers.stream().collect(Collectors.toMap(IDeptEventTargetHandler::targetSysCode, Function.identity()));
    }

    @Override
    public MdmDeptDispatchRoundResult runOnce() {
        if (!properties.isEnabled()) {
            log.info("【{}】分发跳过, reason=开关关闭", BIZ);
            return MdmDeptDispatchRoundResult.skippedResult();
        }
        int staleReset = mdmDeptEventDispatchService.resetStaleProcessing(properties.getStaleMinutes());
        int distributed = mdmDeptEventDispatchService.dispatchPendingEvents(properties.getBatchSize());
        int claimed = 0;
        int processed = 0;
        int retried = 0;
        int failed = 0;
        for (String target : properties.getTargets()) {
            IDeptEventTargetHandler handler = handlerMap.get(target);
            if (handler == null) {
                log.warn("【{}】下游处理器未实现, 下游={}, 已跳过", BIZ, target);
                continue;
            }
            List<MdmDeptEventDeliveryDO> batch = mdmDeptEventDispatchService.claimBatch(target, properties.getBatchSize(),
                    MdmDeptDispatchConstants.MAX_DELIVERY_RETRY_COUNT);
            logClaimedBatch(target, batch);
            for (MdmDeptEventDeliveryDO delivery : batch) {
                claimed++;
                MdmDeptDO dept = mdmDeptEventDispatchService.findDept(delivery.getDeptId());
                TargetDispatchResult result = execute(handler, dept, delivery);
                if (result.success()) {
                    mdmDeptEventDispatchService.markProcessed(delivery.getId());
                    processed++;
                    continue;
                }
                mdmDeptEventDispatchService.markFailure(delivery.getId(), result.retryable(),
                        MdmDeptDispatchConstants.MAX_DELIVERY_RETRY_COUNT, result.error());
                if (result.retryable()) {
                    retried++;
                } else {
                    failed++;
                }
                alert(delivery, dept, result);
            }
        }
        log.info("【{}】分发轮次完成, 超时回置={}, 分发事件={}, 认领={}, 成功={}, 待重试={}, 业务失败={}",
                BIZ, staleReset, distributed, claimed, processed, retried, failed);
        return new MdmDeptDispatchRoundResult(false, staleReset, distributed, claimed, processed, retried, failed);
    }

    @Override
    public int reopenIgnoredEvent(String eventId) {
        return mdmDeptEventDispatchService.reopenIgnoredEvent(eventId);
    }

    @Override
    public int replayByDeptId(Long deptId) {
        return mdmDeptEventDispatchService.replayByDeptId(deptId);
    }

    /**
     * 一次性打印本轮认领到的投递顺序（企微接口参数在逐条执行时打印）
     *
     * <p>输出顺序与认领 SQL 的 {@code RETURNING} 顺序一致：事件类型
     * CREATE &gt; UPDATE &gt; DISABLE，再按部门层级、创建时间。</p>
     *
     * @param target 下游系统编码
     * @param batch  本轮认领到的投递明细
     */
    private void logClaimedBatch(String target, List<MdmDeptEventDeliveryDO> batch) {
        if (batch.isEmpty()) {
            log.info("【{}】本轮认领明细为空, 下游={}", BIZ, target);
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append("本轮认领明细（顺序即执行顺序）, 下游=").append(target)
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
        alerter.alertDeliveryFailure(delivery, dept == null ? null : dept.getDeptName(), result.retryable(), result.error());
    }
}
