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
import com.cacch.integration.mapper.mdm.StgIhrEmpMapper;
import com.cacch.integration.service.mdm.api.IMdmEmpEventDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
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

    private final StgIhrEmpMapper stgIhrEmpMapper;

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
                delivery.setRequestBody(buildRequestBody(event));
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
     * <p>仅保留企微成员更新所需字段：{@code userid / name / mobile / department /
     * position / gender / alias / enable / direct_leader}。取值口径对齐 ESB 人员同步脚本：
     * userid 取工号、department 取主任职部门映射后的 iHR 部门 ID（单值）、gender 取 1/2、
     * alias 取 iHR 英文名（缺失为空串）、direct_leader 优先行政汇报人。
     * 离职为删除动作，仅保留 userid。</p>
     *
     * @param event 人员变更事件
     * @return JSON 文本
     */
    private String buildRequestBody(MdmEmpEventDO event) {
        Map<String, Object> body = new LinkedHashMap<>();
        MdmEmpDO emp = mdmEmpMapper.selectById(event.getEmpId());
        if (emp == null) {
            log.warn("【{}】参数构造降级, reason=人员主档不存在, empId={}, eventId={}", BIZ, event.getEmpId(), event.getEventId());
            body.put("userid", null);
            return toJson(body);
        }
        body.put("userid", emp.getEmpNo());
        if (MdmEmpDispatchConstants.ACTION_DELETE.equals(resolveAction(event.getEventType()))) {
            return toJson(body);
        }
        body.put("name", emp.getEmpName());
        body.put("mobile", emp.getMobile());

        MdmEmpOrgAssignDO assign = mdmEmpOrgAssignMapper.selectPrincipalActive(event.getEmpId());
        String ihrDeptId = null;
        if (assign == null) {
            log.warn("【{}】参数构造降级, reason=主任职缺失, empId={}, eventId={}", BIZ, event.getEmpId(), event.getEventId());
        } else {
            ihrDeptId = findIhrDeptId(assign.getDeptId());
            if (!StringUtils.hasText(ihrDeptId)) {
                log.warn("【{}】参数构造降级, reason=部门未映射iHR部门ID, empId={}, deptId={}", BIZ, event.getEmpId(), assign.getDeptId());
            }
        }
        body.put("department", ihrDeptId);
        body.put("position", assign == null ? null : assign.getPositionName());
        body.put("gender", resolveGender(emp.getGender()));

        JsonNode raw = readLatestRawStaff(event.getPayload());
        String englishName = text(raw, "englishName");
        body.put("alias", englishName == null ? "" : englishName);
        body.put("enable", MdmEmpDispatchConstants.ENABLE_ON);
        body.put("direct_leader", resolveDirectLeaders(raw));
        return toJson(body);
    }

    /**
     * 读取员工最近一次 iHR 贴源原始报文
     *
     * @param payload 事件明细 JSON（其 meta.ihrStaffId 定位员工）
     * @return 原始报文节点；事件明细缺失 iHR 员工 ID、贴源无数据或解析异常时返回 null
     */
    private JsonNode readLatestRawStaff(String payload) {
        if (!StringUtils.hasText(payload)) {
            return null;
        }
        String ihrStaffId;
        try {
            ihrStaffId = text(MAPPER.readTree(payload).path("meta"), "ihrStaffId");
        } catch (Exception e) {
            log.warn("【{}】参数构造降级, reason=事件明细解析失败", BIZ, e);
            return null;
        }
        if (!StringUtils.hasText(ihrStaffId)) {
            return null;
        }
        String rawJson = stgIhrEmpMapper.selectLatestRawJson(ihrStaffId);
        if (!StringUtils.hasText(rawJson)) {
            return null;
        }
        try {
            return MAPPER.readTree(rawJson);
        } catch (Exception e) {
            log.warn("【{}】参数构造降级, reason=iHR原始报文解析失败, ihrStaffId={}", BIZ, ihrStaffId, e);
            return null;
        }
    }

    /**
     * 性别转换为企微编码
     *
     * @param gender 主档性别 MALE / FEMALE
     * @return 1-男 2-女；其他取值返回 null
     */
    private String resolveGender(String gender) {
        if ("MALE".equals(gender)) {
            return MdmEmpDispatchConstants.GENDER_CODE_MALE;
        }
        if ("FEMALE".equals(gender)) {
            return MdmEmpDispatchConstants.GENDER_CODE_FEMALE;
        }
        return null;
    }

    /**
     * 解析企微直属领导（数组）：优先行政汇报人，否则取第一位上级
     *
     * @param raw iHR 原始报文节点
     * @return 上级 staffId 列表；无上级时返回空列表
     */
    private List<String> resolveDirectLeaders(JsonNode raw) {
        if (raw == null) {
            return List.of();
        }
        JsonNode node = raw.get("superiorsInfo");
        if (node == null || node.isNull()) {
            return List.of();
        }
        JsonNode array = node;
        if (node.isString()) {
            String textValue = node.asString();
            if (!StringUtils.hasText(textValue) || "[]".equals(textValue.trim())) {
                return List.of();
            }
            try {
                array = MAPPER.readTree(textValue);
            } catch (Exception e) {
                log.warn("【{}】参数构造降级, reason=上级信息解析失败", BIZ, e);
                return List.of();
            }
        }
        if (!array.isArray() || array.isEmpty()) {
            return List.of();
        }
        String firstSuperiorId = null;
        for (JsonNode item : array) {
            String superiorId = text(item, "superiorId");
            if (firstSuperiorId == null) {
                firstSuperiorId = superiorId;
            }
            if (MdmEmpDispatchConstants.REPORT_TO_TYPE_ADMIN.equals(text(item, "reportToType"))) {
                return superiorId == null ? List.of() : List.of(superiorId);
            }
        }
        return firstSuperiorId == null ? List.of() : List.of(firstSuperiorId);
    }

    /**
     * 取 JSON 节点指定字段的文本值
     *
     * @param node  JSON 节点，可为空
     * @param field 字段名
     * @return 非空文本；字段缺失、为 null 或空串时返回 null
     */
    private String text(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isObject() || value.isArray()) {
            return null;
        }
        String text = value.asString();
        return StringUtils.hasText(text) ? text : null;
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
