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

import java.util.ArrayList;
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
     * <p>字段口径对齐 ESB「企微人员更新参数封装」脚本：{@code userid} 取工号、
     * {@code biz_mail} 取工作邮箱、{@code department} 取主任职部门映射后的 iHR 部门 ID、
     * {@code gender} 取 1/2、{@code enable} 取 0/1、离职时 {@code position} 固定「已离职」；
     * {@code alias / direct_leader / principalstaffNo / last_update} 取 iHR 最近一次贴源原始报文。</p>
     *
     * <p>动作映射：入职 / 再入职 → 创建（已有下游映射时降级为更新）；离职 → 删除；
     * 调岗 / 属性更新 → 更新。</p>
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

        JsonNode raw = readLatestRawStaff(event.getPayload());
        body.put("staffId", resolveIhrStaffId(event.getPayload(), raw));

        MdmEmpDO emp = mdmEmpMapper.selectById(event.getEmpId());
        if (emp == null) {
            log.warn("【{}】参数构造降级, reason=人员主档不存在, empId={}, eventId={}", BIZ, event.getEmpId(), event.getEventId());
            body.put("userid", null);
            return toJson(body);
        }
        body.put("userid", emp.getEmpNo());
        if (MdmEmpDispatchConstants.ACTION_DELETE.equals(action)) {
            body.put("name", emp.getEmpName());
            return toJson(body);
        }

        List<String> missing = new ArrayList<>();
        body.put("name", emp.getEmpName());
        body.put("mobile", emp.getMobile());
        if (!StringUtils.hasText(emp.getMobile())) {
            missing.add("mobile");
        }
        if (StringUtils.hasText(emp.getWorkEmail())) {
            body.put("biz_mail", emp.getWorkEmail());
        } else {
            body.put("biz_mail", null);
            missing.add("biz_mail");
        }

        MdmEmpOrgAssignDO assign = mdmEmpOrgAssignMapper.selectPrincipalActive(event.getEmpId());
        if (assign == null) {
            log.warn("【{}】参数构造降级, reason=主任职缺失, empId={}, eventId={}", BIZ, event.getEmpId(), event.getEventId());
            body.put("department", null);
            body.put("position", null);
            missing.add("department");
            missing.add("position");
        } else {
            String ihrDeptId = findIhrDeptId(assign.getDeptId());
            if (!StringUtils.hasText(ihrDeptId)) {
                log.warn("【{}】参数构造降级, reason=部门未映射iHR部门ID, empId={}, deptId={}", BIZ, event.getEmpId(), assign.getDeptId());
                missing.add("department");
            }
            body.put("department", ihrDeptId);
            body.put("deptCode", assign.getOrgCode());
            body.put("positionCode", assign.getPositionCode());
            body.put("position", assign.getPositionName());
        }

        boolean leave = isLeaveEvent(event.getEventType(), raw);
        body.put("enable", leave ? MdmEmpDispatchConstants.ENABLE_OFF : MdmEmpDispatchConstants.ENABLE_ON);
        if (leave) {
            body.put("position", MdmEmpDispatchConstants.POSITION_LEFT);
        } else if (!StringUtils.hasText((String) body.get("position"))) {
            missing.add("position");
        }

        String gender = resolveGender(emp.getGender());
        body.put("gender", gender);
        if (gender == null) {
            missing.add("gender");
        }

        if (raw == null) {
            missing.add("raw_json");
            body.put("alias", "");
            body.put("direct_leader", "");
            body.put("principalstaffNo", "");
            body.put("last_update", null);
        } else {
            String englishName = text(raw, "englishName");
            body.put("alias", englishName == null ? "" : englishName);
            body.put("direct_leader", resolveDirectLeader(raw));
            String principalStaffNo = text(raw, "principalstaffno");
            body.put("principalstaffNo", principalStaffNo == null ? "" : principalStaffNo);
            Long lastUpdate = resolveLastUpdate(raw);
            body.put("last_update", lastUpdate);
            if (lastUpdate == null) {
                missing.add("last_update");
            }
        }
        if (!missing.isEmpty()) {
            body.put("missingFields", missing);
        }
        return toJson(body);
    }

    /**
     * 读取员工最近一次 iHR 贴源原始报文
     *
     * @param payload 事件明细 JSON（其 meta.ihrStaffId 定位员工）
     * @return 原始报文节点；定位失败或解析异常时返回 null
     */
    private JsonNode readLatestRawStaff(String payload) {
        String ihrStaffId = resolveIhrStaffId(payload, null);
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
     * 解析 iHR 员工 ID：优先取事件明细 meta，回退取原始报文 staffId
     *
     * @param payload 事件明细 JSON
     * @param raw     iHR 原始报文节点，可为空
     * @return iHR 员工 ID；均缺失时返回 null
     */
    private String resolveIhrStaffId(String payload, JsonNode raw) {
        if (StringUtils.hasText(payload)) {
            try {
                String ihrStaffId = text(MAPPER.readTree(payload).path("meta"), "ihrStaffId");
                if (StringUtils.hasText(ihrStaffId)) {
                    return ihrStaffId;
                }
            } catch (Exception e) {
                log.warn("【{}】参数构造降级, reason=事件明细解析失败", BIZ, e);
            }
        }
        return text(raw, "staffId");
    }

    /**
     * 判断是否离职：事件类型为离职，或 iHR 员工状态为离职
     *
     * @param eventType 事件类型
     * @param raw       iHR 原始报文节点，可为空
     * @return true 表示按离职处理（enable=0、position=已离职）
     */
    private boolean isLeaveEvent(String eventType, JsonNode raw) {
        return MdmEmpEventConstants.EVENT_TYPE_LEAVE.equals(eventType)
                || MdmEmpDispatchConstants.STAFF_STATUS_QUIT.equals(text(raw, "staffStatus"));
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
     * 解析企微直属领导：优先行政汇报人，否则取第一位上级
     *
     * @param raw iHR 原始报文节点
     * @return 上级 staffId；无上级时返回空串
     */
    private String resolveDirectLeader(JsonNode raw) {
        JsonNode node = raw.get("superiorsInfo");
        if (node == null || node.isNull()) {
            return "";
        }
        JsonNode array = node;
        if (node.isString()) {
            String textValue = node.asString();
            if (!StringUtils.hasText(textValue) || "[]".equals(textValue.trim())) {
                return "";
            }
            try {
                array = MAPPER.readTree(textValue);
            } catch (Exception e) {
                log.warn("【{}】参数构造降级, reason=上级信息解析失败", BIZ, e);
                return "";
            }
        }
        if (!array.isArray() || array.isEmpty()) {
            return "";
        }
        String firstSuperiorId = null;
        for (JsonNode item : array) {
            String superiorId = text(item, "superiorId");
            if (firstSuperiorId == null) {
                firstSuperiorId = superiorId;
            }
            if (MdmEmpDispatchConstants.REPORT_TO_TYPE_ADMIN.equals(text(item, "reportToType"))) {
                return superiorId == null ? "" : superiorId;
            }
        }
        return firstSuperiorId == null ? "" : firstSuperiorId;
    }

    /**
     * 解析 iHR 更新标记（毫秒时间戳）
     *
     * @param raw iHR 原始报文节点
     * @return 毫秒时间戳；缺失或非数字时返回 null
     */
    private Long resolveLastUpdate(JsonNode raw) {
        JsonNode node = raw.get("last_update");
        if (node == null || node.isNull()) {
            node = raw.get("lastUpdate");
        }
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asLong();
        }
        try {
            return Long.parseLong(node.asString());
        } catch (NumberFormatException e) {
            return null;
        }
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
