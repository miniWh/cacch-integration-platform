package com.cacch.integration.manager.mdm.api.impl;

import com.cacch.integration.common.config.mdm.MdmEmpDispatchProperties;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchLogConstants;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;
import com.cacch.integration.manager.mdm.api.IMdmEmpEventDispatchManager;
import com.cacch.integration.manager.mdm.model.MdmEmpDispatchRoundResult;
import com.cacch.integration.manager.mdm.support.MdmEmpDispatchAlerter;
import com.cacch.integration.manager.mdm.support.wecom.WeComEmpEventHandler;
import com.cacch.integration.service.mdm.api.IMdmEmpEventDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.concurrent.locks.ReentrantLock;

/**
 * 人员事件分发 Manager 实现
 *
 * <p>一轮流程：扫描待分发事件 → 生成投递明细 → 逐条推送企微通讯录 → 成功置已处理、失败置失败并告警。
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

    private final WeComEmpEventHandler weComEmpEventHandler;

    @Override
    public MdmEmpDispatchRoundResult runOnce(Integer limit) {
        if (!properties.isEnabled()) {
            log.info("【{}】分发跳过, reason=开关关闭", BIZ);
            return MdmEmpDispatchRoundResult.skippedResult();
        }
        if (!roundLock.tryLock()) {
            log.info("【{}】分发跳过, reason=上一轮尚未结束", BIZ);
            return MdmEmpDispatchRoundResult.skippedResult();
        }
        try {
            int batchSize = limit == null ? properties.getBatchSize() : limit;
            int distributed = mdmEmpEventDispatchService.dispatchPendingEvents(batchSize);
            int processed = 0;
            int failed = 0;
            for (String target : properties.getTargets()) {
                if (!MdmEmpDispatchConstants.TARGET_SYS_WECOM.equals(target)) {
                    log.info("【{}】下游跳过, target={}, reason=暂未支持该下游", BIZ, target);
                    continue;
                }
                for (MdmEmpEventDeliveryDO delivery : mdmEmpEventDispatchService.findPendingBatch(target, batchSize)) {
                    if (!mdmEmpEventDispatchService.markProcessing(delivery.getId())) {
                        log.info("【{}】明细跳过, deliveryId={}, reason=已被其他实例领取", BIZ, delivery.getId());
                        continue;
                    }
                    WeComEmpEventHandler.PushOutcome outcome = weComEmpEventHandler.push(delivery);
                    if (outcome.success()) {
                        mdmEmpEventDispatchService.saveResponse(delivery.getId(), outcome.responseBody());
                        mdmEmpEventDispatchService.markProcessed(delivery.getId());
                        saveTargetRef(delivery, target);
                        processed++;
                    } else {
                        mdmEmpEventDispatchService.markFailure(delivery.getId(), outcome.error());
                        alerter.alertDeliveryFailure(delivery, outcome.error());
                        failed++;
                    }
                }
            }
            int pending = 0;
            for (String target : properties.getTargets()) {
                pending += mdmEmpEventDispatchService.countPending(target);
            }
            log.info("【{}】分发轮次完成, limit={}, 分发事件={}, 推送成功={}, 推送失败={}, 待推送明细={}",
                    BIZ, batchSize, distributed, processed, failed, pending);
            return new MdmEmpDispatchRoundResult(false, distributed, processed, failed, pending);
        } catch (Exception e) {
            log.error("【{}】分发轮次异常, 已中止本轮", BIZ, e);
            alertIfDue(e);
            throw e;
        } finally {
            roundLock.unlock();
        }
    }

    /**
     * 推送成功后回写下游实体映射（empId → 企微 userid，取工号）
     *
     * @param delivery 投递明细
     * @param target   下游系统编码
     */
    private void saveTargetRef(MdmEmpEventDeliveryDO delivery, String target) {
        MdmEmpDO emp = mdmEmpEventDispatchService.findEmp(delivery.getEmpId());
        if (emp == null || !StringUtils.hasText(emp.getEmpNo())) {
            log.warn("【{}】映射回写降级, deliveryId={}, empId={}, reason=工号缺失", BIZ, delivery.getId(), delivery.getEmpId());
            return;
        }
        mdmEmpEventDispatchService.saveTargetRef(delivery.getEmpId(), target, emp.getEmpNo());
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
