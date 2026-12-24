package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.config.mdm.MdmEmpDispatchProperties;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchLogConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpEventConstants;
import com.cacch.integration.entity.mdm.IhrDeptIdPair;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import com.cacch.integration.entity.mdm.MdmEmpEventDO;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;
import com.cacch.integration.entity.mdm.MdmEmpOrgAssignDO;
import com.cacch.integration.mapper.mdm.MdmDeptSrcRefMapper;
import com.cacch.integration.mapper.mdm.MdmEmpEventDeliveryMapper;
import com.cacch.integration.mapper.mdm.MdmEmpEventMapper;
import com.cacch.integration.mapper.mdm.MdmEmpMapper;
import com.cacch.integration.mapper.mdm.MdmEmpOrgAssignMapper;
import com.cacch.integration.mapper.mdm.MdmEmpTargetRefMapper;
import com.cacch.integration.service.mdm.api.IMdmEmpEventDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 人员事件分发服务实现
 *
 * <p>与部门分发同构，但当前阶段不调用下游接口：仅把拟推送参数（{@code request_body}）
 * 落到投递明细，由人工核对后确认（{@code PROCESSED}）或驳回（{@code FAILED}）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmEmpEventDispatchServiceImpl implements IMdmEmpEventDispatchService {

    private static final String BIZ = MdmEmpDispatchLogConstants.LOG_BIZ;

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final MdmEmpEventMapper mdmEmpEventMapper;

    private final MdmEmpEventDeliveryMapper mdmEmpEventDeliveryMapper;

    private final MdmEmpTargetRefMapper mdmEmpTargetRefMapper;

    private final MdmEmpOrgAssignMapper mdmEmpOrgAssignMapper;

    private final MdmEmpMapper mdmEmpMapper;

    private final MdmDeptSrcRefMapper mdmDeptSrcRefMapper;

    private final MdmEmpDispatchProperties properties;

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int dispatchPendingEvents(int limit) {
        List<MdmEmpEventDO> events = mdmEmpEventMapper.selectNewEvents(limit);
        if (events.isEmpty()) {
            log.info("【{}】分发终止, reason=无待分发事件", BIZ);
            return 0;
        }
        List<String> targets = properties.getTargets();
        for (MdmEmpEventDO event : events) {
            for (String target : targets) {
                MdmEmpEventDeliveryDO delivery = new MdmEmpEventDeliveryDO();
                delivery.setId(IdWorker.getId());
                delivery.setEventId(event.getEventId());
                delivery.setEmpId(event.getEmpId());
                delivery.setTargetSysCode(target);
                delivery.setEventType(event.getEventType());
                delivery.setStatus(MdmEmpDispatchConstants.DELIVERY_STATUS_PENDING);
                delivery.setRequestBody(buildRequestBody(event, target));
                mdmEmpEventDeliveryMapper.insertIgnore(delivery);
            }
        }
        List<String> eventIds = events.stream().map(MdmEmpEventDO::getEventId).toList();
        mdmEmpEventMapper.markDispatched(eventIds);
        log.info("【{}】分发完成, 事件数={}, 下游数={}, 下游={}", BIZ, events.size(), targets.size(), targets);
        return events.size();
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, readOnly = true, timeout = 10)
    public int countPending(String targetSysCode) {
        return mdmEmpEventDeliveryMapper.countPending(targetSysCode);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void markProcessed(Long deliveryId) {
        mdmEmpEventDeliveryMapper.markProcessed(deliveryId);
        log.info("【{}】核对通过, deliveryId={}", BIZ, deliveryId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void markFailure(Long deliveryId, String error) {
        String detail = truncate(error);
        mdmEmpEventDeliveryMapper.markFailure(deliveryId, detail);
        log.info("【{}】核对不通过已置终态, deliveryId={}, 原因={}", BIZ, deliveryId, detail);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, readOnly = true, timeout = 10)
    public MdmEmpEventDeliveryDO findDelivery(Long deliveryId) {
        return mdmEmpEventDeliveryMapper.selectById(deliveryId);
    }

    @Override
    public MdmEmpDO findEmp(Long empId) {
        return mdmEmpMapper.selectById(empId);
    }

    @Override
    public String findIhrDeptId(Long deptId) {
        if (deptId == null) {
            return null;
        }
        IhrDeptIdPair pair = mdmDeptSrcRefMapper.selectIhrDeptIdPair(deptId);
        return pair == null ? null : pair.getIhrDeptId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public void saveTargetRef(Long empId, String targetSysCode, String targetEntityId) {
        mdmEmpTargetRefMapper.upsert(IdWorker.getId(), empId, targetSysCode, targetEntityId);
        log.info("【{}】下游映射回写完成, empId={}, 下游={}, 下游实体ID={}", BIZ, empId, targetSysCode, targetEntityId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int reopenIgnoredEvent(String eventId) {
        int count = mdmEmpEventMapper.reopenIgnored(eventId);
        log.info("【{}】事件重放设置完成, eventId={}, 影响行数={}", BIZ, eventId, count);
        return count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW, timeout = 30)
    public int requeueFailedByEmpId(Long empId) {
        int count = mdmEmpEventDeliveryMapper.requeueFailedByEmpId(empId);
        if (count > 0) {
            log.info("【{}】失败明细已重置为待核对, empId={}, 重置条数={}", BIZ, empId, count);
        }
        return count;
    }

    /**
     * 构造拟推送参数（供人工核对，不调用下游接口）
     *
     * <p>动作映射：入职 / 再入职 → 创建（已有下游映射时降级为更新）；离职 → 删除；
     * 调岗 / 属性更新 → 更新。部门取主任职所属部门映射到的 iHR 部门 ID（与企微部门 id 同源）。</p>
     *
     * @param event  人员变更事件
     * @param target 下游系统编码
     * @return JSON 文本
     */
    private String buildRequestBody(MdmEmpEventDO event, String target) {
        Map<String, Object> body = new LinkedHashMap<>();
        String action = resolveAction(event.getEventType());
        if (MdmEmpDispatchConstants.ACTION_CREATE.equals(action)
                && StringUtils.hasText(mdmEmpTargetRefMapper.selectTargetId(event.getEmpId(), target))) {
            action = MdmEmpDispatchConstants.ACTION_UPDATE;
        }
        body.put("action", action);
        body.put("eventId", event.getEventId());
        body.put("eventType", event.getEventType());
        body.put("empId", event.getEmpId());

        MdmEmpDO emp = mdmEmpMapper.selectById(event.getEmpId());
        if (emp == null) {
            log.warn("【{}】参数构造降级, reason=人员主档不存在, empId={}, eventId={}", BIZ, event.getEmpId(), event.getEventId());
            body.put("userid", null);
            return toJson(body);
        }
        body.put("userid", emp.getEmpNo());
        if (MdmEmpDispatchConstants.ACTION_DELETE.equals(action)) {
            return toJson(body);
        }
        body.put("name", emp.getEmpName());
        body.put("mobile", emp.getMobile());
        body.put("email", StringUtils.hasText(emp.getWorkEmail()) ? emp.getWorkEmail() : emp.getPersonalEmail());

        MdmEmpOrgAssignDO assign = mdmEmpOrgAssignMapper.selectPrincipalActive(event.getEmpId());
        if (assign == null) {
            log.warn("【{}】参数构造降级, reason=主任职缺失, empId={}, eventId={}", BIZ, event.getEmpId(), event.getEventId());
            body.put("department", List.of());
            return toJson(body);
        }
        body.put("deptCode", assign.getOrgCode());
        body.put("positionCode", assign.getPositionCode());
        body.put("position", assign.getPositionName());
        String ihrDeptId = findIhrDeptId(assign.getDeptId());
        if (!StringUtils.hasText(ihrDeptId)) {
            log.warn("【{}】参数构造降级, reason=部门未映射iHR部门ID, empId={}, deptId={}", BIZ, event.getEmpId(), assign.getDeptId());
        }
        body.put("department", StringUtils.hasText(ihrDeptId) ? List.of(ihrDeptId) : List.of());
        return toJson(body);
    }

    /**
     * 事件类型 → 拟执行动作
     *
     * @param eventType 事件类型
     * @return 拟执行动作
     */
    private String resolveAction(String eventType) {
        if (MdmEmpEventConstants.EVENT_TYPE_HIRE.equals(eventType) || MdmEmpEventConstants.EVENT_TYPE_REHIRE.equals(eventType)) {
            return MdmEmpDispatchConstants.ACTION_CREATE;
        }
        if (MdmEmpEventConstants.EVENT_TYPE_LEAVE.equals(eventType)) {
            return MdmEmpDispatchConstants.ACTION_DELETE;
        }
        return MdmEmpDispatchConstants.ACTION_UPDATE;
    }

    /**
     * 序列化拟推送参数
     *
     * @param body 参数 Map
     * @return JSON 文本
     */
    private String toJson(Map<String, Object> body) {
        return MAPPER.writeValueAsString(body);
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
        return error.length() > MdmEmpDispatchConstants.MAX_ERROR_LENGTH ? error.substring(0, MdmEmpDispatchConstants.MAX_ERROR_LENGTH) : error;
    }
}
