package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.config.mdm.MdmEmpDispatchProperties;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchLogConstants;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;
import com.cacch.integration.manager.mdm.api.IMdmEmpEventDispatchManager;
import com.cacch.integration.manager.mdm.model.MdmEmpDispatchRoundResult;
import com.cacch.integration.manager.mdm.support.MdmEmpDispatchAlerter;
import com.cacch.integration.service.mdm.api.IMdmEmpEventDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.concurrent.locks.ReentrantLock;

/**
 * 人员事件分发 Manager 实现
 *
 * <p>一轮流程：扫描待分发事件 → 生成待核对投递明细 → 统计待核对存量。
 * 本阶段不调用任何下游接口，明细中的 {@code request_body} 由人工核对后确认或驳回；
 * 轮次互斥用应用内锁保证同一实例不重叠执行。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MdmEmpEventDispatchManagerImpl implements IMdmEmpEventDispatchManager {

    private static final String BIZ = MdmEmpDispatchLogConstants.LOG_BIZ;

    /**
     * 轮次互斥锁：避免 ESB 重复触发或上一轮未结束时重叠执行导致重复生成明细
     */
    private final ReentrantLock roundLock = new ReentrantLock();

    /**
     * 最近一次轮次异常告警时间（毫秒），用于按配置间隔去重，避免持续异常每轮刷屏
     */
    private volatile long lastAlertAtMillis;

    private final IMdmEmpEventDispatchService mdmEmpEventDispatchService;

    private final MdmEmpDispatchProperties properties;

    private final MdmEmpDispatchAlerter alerter;

    @Override
    public MdmEmpDispatchRoundResult runOnce() {
        if (!properties.isEnabled()) {
            log.info("【{}】分发跳过, reason=开关关闭", BIZ);
            return MdmEmpDispatchRoundResult.skippedResult();
        }
        if (!roundLock.tryLock()) {
            log.info("【{}】分发跳过, reason=上一轮尚未结束", BIZ);
            return MdmEmpDispatchRoundResult.skippedResult();
        }
        try {
            int distributed = mdmEmpEventDispatchService.dispatchPendingEvents(properties.getBatchSize());
            int pending = 0;
            for (String target : properties.getTargets()) {
                pending += mdmEmpEventDispatchService.countPending(target);
            }
            log.info("【{}】分发轮次完成, 分发事件={}, 待核对明细={}", BIZ, distributed, pending);
            return new MdmEmpDispatchRoundResult(false, distributed, pending);
        } catch (Exception e) {
            log.error("【{}】分发轮次异常, 已中止本轮", BIZ, e);
            alertIfDue(e);
            throw e;
        } finally {
            roundLock.unlock();
        }
    }

    /**
     * 按配置间隔发送轮次异常告警
     *
     * @param cause 异常
     */
    private void alertIfDue(Exception cause) {
        long now = System.currentTimeMillis();
        long intervalMillis = properties.getAlertIntervalMinutes() * 60_000L;
        if (now - lastAlertAtMillis < intervalMillis) {
            log.info("【{}】轮次异常告警已去重, 间隔分钟={}", BIZ, properties.getAlertIntervalMinutes());
            return;
        }
        lastAlertAtMillis = now;
        alerter.alertRoundFailure(cause);
    }

    @Override
    public boolean confirmDelivery(Long deliveryId) {
        MdmEmpEventDeliveryDO delivery = mdmEmpEventDispatchService.findDelivery(deliveryId);
        if (delivery == null || !MdmEmpDispatchConstants.DELIVERY_STATUS_PENDING.equals(delivery.getStatus())) {
            log.info("【{}】核对通过终止, deliveryId={}, reason=明细不存在或状态不是待核对", BIZ, deliveryId);
            return false;
        }
        MdmEmpDO emp = mdmEmpEventDispatchService.findEmp(delivery.getEmpId());
        if (emp == null || !StringUtils.hasText(emp.getEmpNo())) {
            log.warn("【{}】核对通过降级, deliveryId={}, empId={}, reason=工号缺失, 下游映射不回写", BIZ, deliveryId, delivery.getEmpId());
        } else {
            mdmEmpEventDispatchService.saveTargetRef(delivery.getEmpId(), delivery.getTargetSysCode(), emp.getEmpNo());
        }
        mdmEmpEventDispatchService.markProcessed(deliveryId);
        return true;
    }

    @Override
    public boolean rejectDelivery(Long deliveryId, String reason) {
        MdmEmpEventDeliveryDO delivery = mdmEmpEventDispatchService.findDelivery(deliveryId);
        if (delivery == null) {
            log.info("【{}】核对不通过终止, deliveryId={}, reason=明细不存在", BIZ, deliveryId);
            return false;
        }
        mdmEmpEventDispatchService.markFailure(deliveryId, reason);
        return true;
    }

    @Override
    public int reopenIgnoredEvent(String eventId) {
        return mdmEmpEventDispatchService.reopenIgnoredEvent(eventId);
    }

    @Override
    public int requeueFailedByEmpId(Long empId) {
        return mdmEmpEventDispatchService.requeueFailedByEmpId(empId);
    }
}
