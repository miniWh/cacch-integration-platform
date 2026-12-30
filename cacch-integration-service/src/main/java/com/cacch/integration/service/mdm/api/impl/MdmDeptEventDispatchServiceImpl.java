package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.config.mdm.MdmDeptDispatchProperties;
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

    private final MdmDeptDispatchProperties properties;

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
    public void markProcessed(Long deliveryId) {
        mdmDeptEventDeliveryMapper.markProcessed(deliveryId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void markFailure(Long deliveryId, String error) {
        String detail = truncate(error);
        mdmDeptEventDeliveryMapper.markFailure(deliveryId, detail);
        log.info("【{}】投递失败已置终态, deliveryId={}, 原因={}", BIZ, deliveryId, detail);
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
    public int requeueFailedByDeptId(Long deptId) {
        int count = mdmDeptEventDeliveryMapper.requeueFailedByDeptId(deptId);
        if (count > 0) {
            log.info("【{}】失败投递已重置为待投递, deptId={}, 重置条数={}", BIZ, deptId, count);
        }
        return count;
    }

    /**
     * 部门数上限归一：为空或非正数表示不限
     *
     * @param deptLimit 部门数上限
     * @return 可直接用于 SQL LIMIT 的上限值
     */
    private int normalizeDeptLimit(Integer deptLimit) {
        return deptLimit == null || deptLimit <= 0 ? Integer.MAX_VALUE : deptLimit;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, readOnly = true, timeout = 10)
    public List<MdmDeptEventDeliveryDO> findPendingBatchByDept(String targetSysCode, Integer deptLimit) {
        List<MdmDeptEventDeliveryDO> batch = mdmDeptEventDeliveryMapper.selectPendingByDeptLimit(targetSysCode, normalizeDeptLimit(deptLimit));
        if (!batch.isEmpty()) {
            long deptCount = batch.stream().map(MdmDeptEventDeliveryDO::getDeptId).distinct().count();
            log.info("【{}】按部门待投递查询完成, 下游={}, 部门数={}, 明细条数={}", BIZ, targetSysCode, deptCount, batch.size());
        }
        return batch;
    }

    @Override
    public List<Long> findPendingDeptIds(String targetSysCode, Integer deptLimit) {
        return mdmDeptEventDeliveryMapper.selectPendingDeptIds(targetSysCode, normalizeDeptLimit(deptLimit));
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
