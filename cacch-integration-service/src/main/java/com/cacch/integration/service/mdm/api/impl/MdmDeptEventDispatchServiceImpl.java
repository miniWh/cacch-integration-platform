package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.config.mdm.MdmEventDispatchProperties;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.entity.mdm.IhrDeptIdPair;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.mapper.mdm.MdmDeptEventDeliveryMapper;
import com.cacch.integration.mapper.mdm.MdmDeptEventMapper;
import com.cacch.integration.mapper.mdm.MdmDeptMapper;
import com.cacch.integration.mapper.mdm.MdmDeptSrcRefMapper;
import com.cacch.integration.mapper.mdm.MdmDeptTargetRefMapper;
import com.cacch.integration.service.mdm.api.IMdmDeptEventDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 部门事件分发服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmDeptEventDispatchServiceImpl implements IMdmDeptEventDispatchService {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    private final MdmDeptEventMapper mdmDeptEventMapper;

    private final MdmDeptEventDeliveryMapper mdmDeptEventDeliveryMapper;

    private final MdmDeptTargetRefMapper mdmDeptTargetRefMapper;

    private final MdmDeptSrcRefMapper mdmDeptSrcRefMapper;

    private final MdmDeptMapper mdmDeptMapper;

    private final MdmEventDispatchProperties properties;

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int dispatchPendingEvents(int limit) {
        List<MdmDeptEventDO> events = mdmDeptEventMapper.selectNewEvents(limit);
        if (events.isEmpty()) {
            log.info("【{}】分发终止, reason=无待分发事件", BIZ);
            return 0;
        }
        List<String> targets = properties.getTargets();
        for (MdmDeptEventDO event : events) {
            for (String target : targets) {
                MdmDeptEventDeliveryDO delivery = new MdmDeptEventDeliveryDO();
                delivery.setId(IdWorker.getId());
                delivery.setEventId(event.getEventId());
                delivery.setDeptId(event.getDeptId());
                delivery.setTargetSysCode(target);
                delivery.setEventType(event.getEventType());
                delivery.setStatus(MdmDeptDispatchConstants.DELIVERY_STATUS_PENDING);
                mdmDeptEventDeliveryMapper.insertIgnore(delivery);
            }
        }
        List<String> eventIds = events.stream().map(MdmDeptEventDO::getEventId).toList();
        mdmDeptEventMapper.markDispatched(eventIds);
        log.info("【{}】分发完成, 事件数={}, 下游数={}, 下游={}", BIZ, events.size(), targets.size(), targets);
        return events.size();
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int resetStaleProcessing(int staleMinutes) {
        int count = mdmDeptEventDeliveryMapper.resetStaleProcessing(staleMinutes);
        if (count > 0) {
            log.info("【{}】超时回置完成, 回置条数={}, 阈值分钟={}", BIZ, count, staleMinutes);
        }
        return count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public List<MdmDeptEventDeliveryDO> claimBatch(String targetSysCode, int limit, int maxRetryCount) {
        List<MdmDeptEventDeliveryDO> batch = mdmDeptEventDeliveryMapper.claimPendingBatch(targetSysCode, limit, maxRetryCount);
        if (!batch.isEmpty()) {
            log.info("【{}】认领完成, 下游={}, 认领条数={}", BIZ, targetSysCode, batch.size());
        }
        return batch;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void markProcessed(Long deliveryId) {
        mdmDeptEventDeliveryMapper.markProcessed(deliveryId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void markFailure(Long deliveryId, boolean retryable, int maxRetryCount, String error) {
        String detail = truncate(error);
        mdmDeptEventDeliveryMapper.markFailure(deliveryId, retryable, maxRetryCount, detail);
        if (retryable && maxRetryCount > 1) {
            // 达到上限时 SQL 已置 FAILED，但从调用侧可重试语义仍记录 INFO
            log.info("【{}】投递失败待重试, deliveryId={}, 最大次数={}, 原因={}", BIZ, deliveryId, maxRetryCount, detail);
        } else {
            log.warn("【{}】投递失败需人工介入, deliveryId={}, 最大次数={}, 原因={}", BIZ, deliveryId, maxRetryCount, detail);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public boolean tryMarkAlerted(Long deliveryId, int alertIntervalMinutes) {
        return mdmDeptEventDeliveryMapper.markAlerted(deliveryId, alertIntervalMinutes) > 0;
    }

    @Override
    public MdmDeptDO findDept(Long deptId) {
        return mdmDeptMapper.selectById(deptId);
    }

    @Override
    public String findTargetId(Long deptId, String targetSysCode) {
        return mdmDeptTargetRefMapper.selectTargetId(deptId, targetSysCode);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void saveTargetRef(Long deptId, String targetSysCode, String targetEntityId) {
        mdmDeptTargetRefMapper.upsert(IdWorker.getId(), deptId, targetSysCode, targetEntityId);
        log.info("【{}】下游映射回写完成, deptId={}, 下游={}, 下游实体ID={}", BIZ, deptId, targetSysCode, targetEntityId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void removeTargetRef(Long deptId, String targetSysCode) {
        mdmDeptTargetRefMapper.logicDelete(deptId, targetSysCode);
        log.info("【{}】下游映射已删除, deptId={}, 下游={}", BIZ, deptId, targetSysCode);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int reopenIgnoredEvent(String eventId) {
        int count = mdmDeptEventMapper.reopenIgnored(eventId);
        log.info("【{}】事件重放设置完成, eventId={}, 影响行数={}", BIZ, eventId, count);
        return count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int replayByDeptId(Long deptId) {
        int events = mdmDeptEventMapper.resetEventsByDeptId(deptId);
        int deliveries = mdmDeptEventDeliveryMapper.logicDeleteByDeptId(deptId);
        int refs = mdmDeptTargetRefMapper.logicDeleteAllByDeptId(deptId);
        int total = events + deliveries + refs;
        log.info("【{}】通用重放完成, deptId={}, 事件重置={}, 投递删除={}, 映射删除={}, 合计={}", BIZ, deptId, events, deliveries, refs, total);
        return total;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, readOnly = true, timeout = 10)
    public IhrDeptIdPair findIhrDeptIdPair(Long deptId) {
        return mdmDeptSrcRefMapper.selectIhrDeptIdPair(deptId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void recordRequest(Long deliveryId, String requestJson) {
        mdmDeptEventDeliveryMapper.recordRequest(deliveryId, requestJson);
        log.debug("【{}】请求参数已留档, deliveryId={}, 请求参数={}", BIZ, deliveryId, requestJson);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void recordResponse(Long deliveryId, String responseJson) {
        mdmDeptEventDeliveryMapper.recordResponse(deliveryId, responseJson);
        log.debug("【{}】响应参数已留档, deliveryId={}, 响应参数={}", BIZ, deliveryId, responseJson);
    }

    /**
     * 截断失败原因，避免超出列长度导致状态更新失败
     *
     * @param error 原始失败原因
     * @return 截断后的文本
     */
    private String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() > MdmDeptDispatchConstants.MAX_ERROR_LENGTH ? error.substring(0, MdmDeptDispatchConstants.MAX_ERROR_LENGTH) : error;
    }
}
