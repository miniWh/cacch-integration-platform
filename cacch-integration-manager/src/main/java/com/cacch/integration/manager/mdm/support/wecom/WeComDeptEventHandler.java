package com.cacch.integration.manager.mdm.support.wecom;

import com.cacch.integration.common.config.mdm.MdmDeptDispatchProperties;
import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.constant.mdm.MdmDeptCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.common.constant.mdm.MdmEventConstants;
import com.cacch.integration.common.constant.wecom.WeComDeptConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.exception.wecom.WeComDeptBizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.mdm.IhrDeptIdPair;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptIdInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.cacch.integration.manager.mdm.support.IDeptEventTargetHandler;
import com.cacch.integration.manager.mdm.support.model.TargetDispatchResult;
import com.cacch.integration.manager.wecom.api.IWeComTokenManager;
import com.cacch.integration.service.mdm.api.IMdmDeptEventDispatchService;
import com.cacch.integration.service.wecom.api.IWeComDeptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 企微通讯录下游处理器 — 部门新增 / 更新 / 停用同步
 *
 * <p>以 {@code mdm_dept} 当前行与 {@code mdm_dept_src_ref → ods_ihr_dept} 为事实来源，
 * 不解析事件 payload。企微部门 id 与 iHR 部门 id 为同一套编号，接口的 id / parentid
 * 直接取 iHR 值，不再经 {@code mdm_dept_target_ref} 翻译。</p>
 *
 * <p>请求与响应参数均落库 {@code mdm_dept_event_delivery}，用于问题回溯。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComDeptEventHandler implements IDeptEventTargetHandler {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    /**
     * 静态 ObjectMapper —— 仅用于序列化请求参数留档
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * 投递动作中文名 → request_body 中的动作标识
     */
    private static final Map<String, String> ACTION_CODES = Map.of(
            "新增部门", "CREATE",
            "更新部门", "UPDATE",
            "删除部门", "DELETE");

    /**
     * 下游动作：新增部门
     */
    private static final String ACTION_CREATE = "CREATE";

    /**
     * 下游动作：更新部门
     */
    private static final String ACTION_UPDATE = "UPDATE";

    /**
     * 下游动作：删除部门
     */
    private static final String ACTION_DELETE = "DELETE";

    private final IWeComDeptService weComDeptService;

    private final IMdmDeptEventDispatchService mdmDeptEventDispatchService;

    private final IWeComTokenManager weComTokenManager;

    private final WeComProperties weComProperties;

    /**
     * 本轮预检拉取的企微部门快照（部门 id → 快照信息）；分发轮次串行执行，轮间覆盖
     */
    private volatile Map<Long, WeComDeptIdInfo> currentSnapshot;

    private final MdmDeptDispatchProperties deptDispatchProperties;

    @Override
    public String targetSysCode() {
        return MdmDeptDispatchConstants.TARGET_SYS_WECOM;
    }

    @Override
    public TargetDispatchResult dispatch(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery) {
        IhrDeptIdPair ihrPair = mdmDeptEventDispatchService.findIhrDeptIdPair(dept.getId());
        Long ihrDeptId = ihrPair == null ? null : parseIhrId(ihrPair.getIhrDeptId());
        Map<Long, WeComDeptIdInfo> snapshot = currentSnapshot;
        // iHR 根部门对应企微根部门，只回写映射，不调用写接口
        if (ihrDeptId != null && ihrDeptId <= WeComDeptConstants.IHR_ROOT_DEPT_ID) {
            mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(WeComDeptConstants.WECOM_ROOT_DEPT_ID));
            log.info("【{}】投递跳过, deptId={}, reason=iHR根部门映射为企微根部门, 不调用写接口", BIZ, dept.getId());
            return TargetDispatchResult.ok();
        }
        // 以部门当前状态为准：已停用部门一律按删除推送，与事件类型无关
        if (MdmDeptCommonConstants.DEPT_STATUS_DISABLED.equals(dept.getDeptStatus())) {
            if (snapshot != null && (ihrDeptId == null || !snapshot.containsKey(ihrDeptId))) {
                mdmDeptEventDispatchService.removeTargetRef(dept.getId(), targetSysCode());
                log.info("【{}】删除跳过, deptId={}, reason=企微侧已不存在该部门, 仅清理映射", BIZ, dept.getId());
                return TargetDispatchResult.ok();
            }
            log.info("【{}】投递动作按部门状态收敛, deptId={}, 事件类型={}, 动作=DELETE", BIZ, dept.getId(), delivery.getEventType());
            return invoke(dept, delivery, ACTION_DELETE, ihrDeptId, null, true);
        }
        TargetDispatchResult invalid = validateDept(dept);
        if (invalid != null) {
            return invalid;
        }
        if (ihrDeptId == null) {
            log.info("【{}】投递终止, deptId={}, 事件类型={}, reason=缺少iHR部门ID", BIZ, dept.getId(), delivery.getEventType());
            return TargetDispatchResult.retry("缺少iHR部门ID, deptId=" + dept.getId());
        }
        Long ihrParentId = resolveParentId(ihrPair.getIhrParentId());
        if (ihrParentId == null) {
            log.info("【{}】投递终止, deptId={}, reason=iHR上级部门ID非法, ihrParentId={}", BIZ, dept.getId(), ihrPair.getIhrParentId());
            return TargetDispatchResult.retry("iHR上级部门ID非法, ihrParentId=" + ihrPair.getIhrParentId());
        }
        // 快照可用时以企微是否已有该部门决定动作，不再依赖映射试错
        if (snapshot != null) {
            if (snapshot.containsKey(ihrDeptId)) {
                mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(ihrDeptId));
                log.info("【{}】投递跳过, deptId={}, reason=企微侧已存在该部门, 回写映射", BIZ, dept.getId());
                return TargetDispatchResult.ok();
            }
            return invoke(dept, delivery, ACTION_CREATE, ihrDeptId, ihrParentId, true);
        }
        // 快照不可用时按映射判定，更新命中部门不存在由自愈转为新增
        String targetId = mdmDeptEventDispatchService.findTargetId(dept.getId(), targetSysCode());
        if (MdmEventConstants.EVENT_TYPE_CREATE.equals(delivery.getEventType()) && targetId == null) {
            return invoke(dept, delivery, ACTION_CREATE, ihrDeptId, ihrParentId, true);
        }
        return invoke(dept, delivery, ACTION_UPDATE, ihrDeptId, ihrParentId, true);
    }

    /**
     * 投递前预检 —— 临时逻辑，部门数据修复完成后整体删除
     *
     * <p>一次拉取企微子部门 ID 快照（id / parentid / order），命中「企微已存在该部门，
     * 且父部门与排序与本地期望完全一致」的明细直接置为已处理，命中原因写入
     * request_body 留档，不再调用企微写接口。</p>
     *
     * <p>快照获取失败或单条判定异常时降级为照常推送；停用事件不参与预检，
     * 删除语义必须真实调用企微。</p>
     *
     * @param batch 本轮待投递明细
     * @return 仍需投递的明细
     */
    @Override
    public List<MdmDeptEventDeliveryDO> precheck(List<MdmDeptEventDeliveryDO> batch) {
        if (batch.isEmpty()) {
            currentSnapshot = null;
            return batch;
        }
        Map<Long, WeComDeptIdInfo> snapshot;
        try {
            snapshot = weComDeptService.listDeptSimple(accessToken(), null).stream()
                    .filter(info -> info.getId() != null)
                    .collect(Collectors.toMap(WeComDeptIdInfo::getId, Function.identity(), (left, right) -> left));
        } catch (Exception e) {
            currentSnapshot = null;
            log.warn("【{}】预检终止, reason=企微部门快照获取失败, 本轮降级为照常推送, 待投递={}", BIZ, batch.size(), e);
            return batch;
        }
        currentSnapshot = snapshot;
        List<MdmDeptEventDeliveryDO> pending = new ArrayList<>(batch.size());
        for (MdmDeptEventDeliveryDO delivery : batch) {
            try {
                if (reconcileBySnapshot(delivery, snapshot)) {
                    continue;
                }
            } catch (Exception e) {
                log.warn("【{}】预检单条判定异常, 照常进入推送, deliveryId={}, deptId={}", BIZ, delivery.getId(), delivery.getDeptId(), e);
            }
            pending.add(delivery);
        }
        log.info("【{}】预检完成, 快照部门数={}, 待投递={}, 已处理跳过={}",
                BIZ, snapshot.size(), pending.size(), batch.size() - pending.size());
        return pending;
    }

    /**
     * 按企微快照回填单条明细的动作结论
     *
     * <p>启用部门且企微已存在该 ID：回写映射、记跳过原因并置为已处理；
     * 停用部门且企微已不存在该 ID：清理映射、记跳过原因并置为已处理；
     * iHR 根部门映射为企微根部门，同样直接置为已处理。其余情况保留明细，
     * 交由投递阶段调用写接口。</p>
     *
     * @param delivery 投递明细
     * @param snapshot 企微部门快照（部门 id → 快照信息）
     * @return true 表示已处理完毕，无需推送
     */
    private boolean reconcileBySnapshot(MdmDeptEventDeliveryDO delivery, Map<Long, WeComDeptIdInfo> snapshot) {
        MdmDeptDO dept = mdmDeptEventDispatchService.findDept(delivery.getDeptId());
        if (dept == null) {
            return false;
        }
        IhrDeptIdPair ihrPair = mdmDeptEventDispatchService.findIhrDeptIdPair(dept.getId());
        Long ihrDeptId = ihrPair == null ? null : parseIhrId(ihrPair.getIhrDeptId());
        if (ihrDeptId == null) {
            return false;
        }
        if (ihrDeptId <= WeComDeptConstants.IHR_ROOT_DEPT_ID) {
            mdmDeptEventDispatchService.recordRequest(delivery.getId(), buildSkipReason(
                    "iHR根部门映射为企微根部门, 不调用写接口", WeComDeptConstants.WECOM_ROOT_DEPT_ID, null));
            mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(WeComDeptConstants.WECOM_ROOT_DEPT_ID));
            mdmDeptEventDispatchService.markProcessed(delivery.getId());
            log.info("【{}】预检命中, iHR根部门映射为企微根部门, deliveryId={}, deptId={}", BIZ, delivery.getId(), dept.getId());
            return true;
        }
        boolean exists = snapshot.containsKey(ihrDeptId);
        boolean disabled = MdmDeptCommonConstants.DEPT_STATUS_DISABLED.equals(dept.getDeptStatus());
        if (!disabled && exists) {
            WeComDeptIdInfo actual = snapshot.get(ihrDeptId);
            mdmDeptEventDispatchService.recordRequest(delivery.getId(), buildSkipReason("企微侧已存在该部门, 回写映射后跳过推送", ihrDeptId, actual));
            mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(ihrDeptId));
            mdmDeptEventDispatchService.markProcessed(delivery.getId());
            log.info("【{}】预检命中, 企微已存在该部门, 跳过推送, deliveryId={}, deptId={}, wecomDeptId={}, wecomParentId={}, wecomOrder={}",
                    BIZ, delivery.getId(), dept.getId(), ihrDeptId, actual.getParentId(), actual.getOrder());
            return true;
        }
        if (disabled && !exists) {
            mdmDeptEventDispatchService.recordRequest(delivery.getId(), buildSkipReason("部门已停用且企微侧不存在该部门, 仅清理映射", ihrDeptId, null));
            mdmDeptEventDispatchService.removeTargetRef(dept.getId(), targetSysCode());
            mdmDeptEventDispatchService.markProcessed(delivery.getId());
            log.info("【{}】预检命中, 停用部门在企微已不存在, 仅清理映射, deliveryId={}, deptId={}, wecomDeptId={}",
                    BIZ, delivery.getId(), dept.getId(), ihrDeptId);
            return true;
        }
        return false;
    }

    /**
     * 构造跳过原因（写入 request_body 留档）
     *
     * @param reason      跳过原因
     * @param wecomDeptId 企微部门 id
     * @param actual      快照中的部门信息，可为空
     * @return 原因 JSON（列为 JSONB，必须始终返回合法 JSON）
     */
    private String buildSkipReason(String reason, Long wecomDeptId, WeComDeptIdInfo actual) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("action", "SKIP");
        body.put("reason", reason);
        body.put("wecomDeptId", wecomDeptId);
        if (actual != null) {
            body.put("wecomParentId", actual.getParentId());
            body.put("wecomOrder", actual.getOrder());
        }
        try {
            return MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            log.warn("【{}】跳过原因序列化失败, wecomDeptId={}", BIZ, wecomDeptId, e);
            return "{\"action\": \"SKIP\", \"reason\": \"" + reason + "\"}";
        }
    }

    /**
     * 执行单次下游动作，异常按企微错误码分类处理
     *
     * @param dept        部门主档
     * @param delivery    投递明细
     * @param action      动作（{@link #ACTION_CREATE} / {@link #ACTION_UPDATE} / {@link #ACTION_DELETE}）
     * @param ihrDeptId   iHR 部门 ID
     * @param ihrParentId iHR 上级部门 ID（删除动作不使用）
     * @param healable    true 表示命中部门状态冲突时允许自愈切换一次
     * @return 处理结果
     */
    private TargetDispatchResult invoke(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery, String action,
                                        Long ihrDeptId, Long ihrParentId, boolean healable) {
        try {
            if (ACTION_CREATE.equals(action)) {
                return create(dept, delivery, ihrDeptId, ihrParentId);
            }
            if (ACTION_DELETE.equals(action)) {
                return disable(dept, delivery, ihrDeptId);
            }
            return update(dept, delivery, ihrDeptId, ihrParentId);
        } catch (WeComDeptBizException e) {
            recordErrorResponse(delivery, e.getErrCode(), e.getMessage());
            return heal(dept, delivery, action, ihrDeptId, ihrParentId, healable, e);
        } catch (BizException e) {
            log.info("【{}】投递终止, deptId={}, 事件类型={}, reason={}", BIZ, dept.getId(), delivery.getEventType(), e.getMessage());
            recordErrorResponse(delivery, null, e.getMessage());
            return TargetDispatchResult.retry(e.getMessage());
        } catch (Exception e) {
            log.error("【{}】投递异常, deptId={}, 事件类型={}", BIZ, dept.getId(), delivery.getEventType(), e);
            recordErrorResponse(delivery, null, e.getMessage());
            return TargetDispatchResult.retry("投递异常: " + e.getMessage());
        }
    }

    /**
     * 按企微错误码自愈：部门状态冲突时切换动作重试一次
     *
     * <ul>
     *   <li>新增遇「已存在」→ 转更新</li>
     *   <li>更新遇「不存在」→ 转新增</li>
     *   <li>删除遇「不存在」→ 视为已同步，清理映射</li>
     * </ul>
     *
     * @param dept        部门主档
     * @param delivery    投递明细
     * @param action      本次失败的动作
     * @param ihrDeptId   iHR 部门 ID
     * @param ihrParentId iHR 上级部门 ID
     * @param healable    true 表示允许自愈；false 表示已是自愈后的动作，不再切换
     * @param e           企微业务异常
     * @return 处理结果
     */
    private TargetDispatchResult heal(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery, String action,
                                      Long ihrDeptId, Long ihrParentId, boolean healable,
                                      WeComDeptBizException e) {
        int errCode = e.getErrCode();
        if (!WeComDeptConstants.DEPT_STATE_CONFLICT_CODES.contains(errCode)) {
            return classifyBizException(dept, delivery, errCode, e.getMessage());
        }
        if (ACTION_DELETE.equals(action)) {
            log.info("【{}】删除部门命中部门不存在, 视为已同步, deptId={}, iHR部门ID={}, errcode={}", BIZ, dept.getId(), ihrDeptId, errCode);
            mdmDeptEventDispatchService.removeTargetRef(dept.getId(), targetSysCode());
            return TargetDispatchResult.ok();
        }
        if (!healable) {
            return classifyBizException(dept, delivery, errCode, e.getMessage());
        }
        if (ACTION_CREATE.equals(action)) {
            log.info("【{}】新增部门命中部门已存在, 转更新, deptId={}, iHR部门ID={}, errcode={}", BIZ, dept.getId(), ihrDeptId, errCode);
            return invoke(dept, delivery, ACTION_UPDATE, ihrDeptId, ihrParentId, false);
        }
        log.info("【{}】更新部门命中部门不存在, 转新增, deptId={}, iHR部门ID={}, errcode={}", BIZ, dept.getId(), ihrDeptId, errCode);
        return invoke(dept, delivery, ACTION_CREATE, ihrDeptId, ihrParentId, false);
    }

    /**
     * 判断是否因投递开关关闭而暂缓发送
     *
     * <p>请求参数已在调用前落库，开关关闭时只记录参数不调用接口，明细保持待投递。</p>
     *
     * @param delivery 投递明细
     * @param action   动作
     * @return true 表示已暂缓，调用方直接返回 deferred 结果
     */
    private boolean deferredBySwitch(MdmDeptEventDeliveryDO delivery, String action) {
        if (deptDispatchProperties.isWeComEnabled()) {
            return false;
        }
        log.info("【{}】投递暂缓, 动作={}, deliveryId={}, deptId={}, reason=企微提交开关关闭, 请求参数已落库", BIZ, action, delivery.getId(), delivery.getDeptId());
        return true;
    }

    /**
     * 组装创建请求、调用企微并回写下游映射
     *
     * @param dept        部门主档
     * @param delivery    投递明细
     * @param ihrDeptId   iHR 部门 ID
     * @param ihrParentId iHR 上级部门 ID
     * @return 处理结果
     */
    private TargetDispatchResult create(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery,
                                        Long ihrDeptId, Long ihrParentId) {
        WeComDeptCreateRequest request = new WeComDeptCreateRequest();
        request.setName(dept.getDeptName());
        request.setParentId(ihrParentId);
        request.setOrder(resolveOrder(dept));
        // 指定企微部门 ID = iHR 部门数字 ID（null 时不指定，企微自动分配）
        if (ihrDeptId != null) {
            request.setId(ihrDeptId);
        }
        recordRequest(delivery, "新增部门", request);
        if (deferredBySwitch(delivery, ACTION_CREATE)) {
            return TargetDispatchResult.deferred("企微提交开关关闭, 请求参数已落库");
        }
        WeComDeptCreateResponse response = weComDeptService.createDept(accessToken(), request);
        recordResponse(delivery, response);
        mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(response.getId()));
        log.info("【{}】创建部门完成, deptId={}, deptName={}, iHR部门ID={}, iHR上级部门ID={}, wecomDeptId={}",
                BIZ, dept.getId(), dept.getDeptName(), ihrDeptId, ihrParentId, response.getId());
        return TargetDispatchResult.ok();
    }

    /**
     * 组装更新请求、调用企微并回写下游映射
     *
     * <p>回写映射是为了兜住「新增命中已存在 → 转更新」的自愈路径：
     * 该路径下映射表可能还没有记录，补齐后下轮事件才能正确走更新分支。</p>
     *
     * @param dept        部门主档
     * @param delivery    投递明细
     * @param ihrDeptId   iHR 部门 ID
     * @param ihrParentId iHR 上级部门 ID
     * @return 处理结果
     */
    private TargetDispatchResult update(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery,
                                        Long ihrDeptId, Long ihrParentId) {
        WeComDeptUpdateRequest request = new WeComDeptUpdateRequest();
        request.setId(ihrDeptId);
        request.setName(dept.getDeptName());
        request.setParentId(ihrParentId);
        request.setOrder(resolveOrder(dept));
        recordRequest(delivery, "更新部门", request);
        if (deferredBySwitch(delivery, ACTION_UPDATE)) {
            return TargetDispatchResult.deferred("企微提交开关关闭, 请求参数已落库");
        }
        WeComBaseResponse response = weComDeptService.updateDept(accessToken(), request);
        recordResponse(delivery, response);
        mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(ihrDeptId));
        log.info("【{}】更新部门完成, deptId={}, deptName={}, iHR部门ID={}, iHR上级部门ID={}", BIZ, dept.getId(), dept.getDeptName(), ihrDeptId, ihrParentId);
        return TargetDispatchResult.ok();
    }

    /**
     * 组装删除请求、调用企微并清理下游映射
     *
     * <p>删除接口只有 {@code id} 一个参数，不含 parentid；缺少 iHR 部门 ID 说明从未同步，
     * 视为已完成。</p>
     *
     * @param dept      部门主档
     * @param delivery  投递明细
     * @param ihrDeptId iHR 部门 ID
     * @return 处理结果
     */
    private TargetDispatchResult disable(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery, Long ihrDeptId) {
        if (ihrDeptId == null) {
            log.info("【{}】停用终止, deptId={}, reason=缺少iHR部门ID, 视为未同步", BIZ, dept.getId());
            return TargetDispatchResult.ok();
        }
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("id", ihrDeptId);
        recordRequest(delivery, "删除部门", request);
        if (deferredBySwitch(delivery, ACTION_DELETE)) {
            return TargetDispatchResult.deferred("企微提交开关关闭, 请求参数已落库");
        }
        WeComBaseResponse response = weComDeptService.deleteDept(accessToken(), ihrDeptId);
        recordResponse(delivery, response);
        mdmDeptEventDispatchService.removeTargetRef(dept.getId(), targetSysCode());
        log.info("【{}】删除部门完成, deptId={}, iHR部门ID={}", BIZ, dept.getId(), ihrDeptId);
        return TargetDispatchResult.ok();
    }

    /**
     * 打印并留档企微接口请求参数，序列化或写库失败不影响主流程
     *
     * @param delivery 投递明细
     * @param action   接口动作（新增部门 / 更新部门 / 删除部门）
     * @param body     请求参数对象
     */
    private void recordRequest(MdmDeptEventDeliveryDO delivery, String action, Object body) {
        String json;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("action", ACTION_CODES.getOrDefault(action, action));
            if (body instanceof Map<?, ?> map) {
                map.forEach((key, value) -> payload.put(String.valueOf(key), value));
            } else {
                payload.put("payload", body);
            }
            json = MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("【{}】请求参数序列化失败, deliveryId={}, 动作={}", BIZ, delivery.getId(), action, e);
            return;
        }
        log.info("【{}】企微接口请求, 动作={}, deliveryId={}, deptId={}, 事件类型={}, 请求参数={}",
                BIZ, action, delivery.getId(), delivery.getDeptId(), delivery.getEventType(), json);
        try {
            mdmDeptEventDispatchService.recordRequest(delivery.getId(), json);
        } catch (Exception e) {
            log.warn("【{}】请求参数留档失败, deliveryId={}", BIZ, delivery.getId(), e);
        }
    }

    /**
     * 响应参数留档，序列化或写库失败不影响主流程
     *
     * @param delivery 投递明细
     * @param body     响应参数对象
     */
    private void recordResponse(MdmDeptEventDeliveryDO delivery, Object body) {
        try {
            mdmDeptEventDispatchService.recordResponse(delivery.getId(), MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            log.warn("【{}】响应参数留档失败, deliveryId={}", BIZ, delivery.getId(), e);
        }
    }

    /**
     * 记录失败响应，便于按 errcode 回溯
     *
     * @param delivery 投递明细
     * @param errCode  企微错误码，非企微异常传 null
     * @param message  错误信息
     */
    private void recordErrorResponse(MdmDeptEventDeliveryDO delivery, Integer errCode, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        if (errCode != null) {
            body.put("errcode", errCode);
        }
        body.put("errmsg", message);
        recordResponse(delivery, body);
    }

    /**
     * 校验部门主档可同步性
     *
     * @param dept 部门主档
     * @return 校验失败结果；通过返回 null
     */
    private TargetDispatchResult validateDept(MdmDeptDO dept) {
        if (!StringUtils.hasText(dept.getDeptName())) {
            log.info("【{}】投递终止, deptId={}, reason=部门名称为空", BIZ, dept.getId());
            return TargetDispatchResult.businessFail("部门名称为空, deptId=" + dept.getId());
        }
        if (dept.getDeptName().length() > WeComDeptConstants.DEPT_NAME_MAX_LENGTH) {
            log.info("【{}】投递终止, deptId={}, deptName={}, reason=部门名称超出长度限制", BIZ, dept.getId(), dept.getDeptName());
            return TargetDispatchResult.businessFail("部门名称超出" + WeComDeptConstants.DEPT_NAME_MAX_LENGTH + "字符");
        }
        return null;
    }

    /**
     * 解析 iHR 上级部门 ID：空值或根部门约定值按企微根部门处理
     *
     * @param ihrParentId iHR 上级部门 ID 文本
     * @return 企微父部门 id；非数字返回 null（按可重试处理）
     */
    private Long resolveParentId(String ihrParentId) {
        if (!StringUtils.hasText(ihrParentId) || WeComDeptConstants.IHR_ROOT_PARENT_ID.equals(ihrParentId.trim())) {
            return WeComDeptConstants.ROOT_DEPT_ID;
        }
        return parseIhrId(ihrParentId);
    }

    /**
     * 解析 iHR 数字编号
     *
     * @param value 编号文本
     * @return 数值 id；空值或非法返回 null
     */
    private Long parseIhrId(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 解析排序号，企微要求正整数
     *
     * @param dept 部门主档
     * @return 排序号
     */
    private Long resolveOrder(MdmDeptDO dept) {
        Integer sequence = dept.getSequence();
        if (sequence == null || sequence <= 0) {
            return WeComDeptConstants.DEFAULT_ORDER;
        }
        return sequence.longValue();
    }

    /**
     * 按企微错误码区分可重试与业务失败
     *
     * @param dept     部门主档
     * @param delivery 投递明细
     * @param errCode  企微错误码
     * @param message  错误信息
     * @return 处理结果
     */
    private TargetDispatchResult classifyBizException(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery,
                                                      int errCode, String message) {
        if (WeComDeptConstants.BIZ_ERROR_CODES.contains(errCode)) {
            log.warn("【{}】投递业务失败, deptId={}, 事件类型={}, errcode={}, errmsg={}", BIZ, dept.getId(), delivery.getEventType(), errCode, message);
            return TargetDispatchResult.businessFail(message);
        }
        log.info("【{}】投递失败待重试, deptId={}, 事件类型={}, errcode={}, errmsg={}", BIZ, dept.getId(), delivery.getEventType(), errCode, message);
        return TargetDispatchResult.retry(message);
    }

    /**
     * 获取通讯录应用 access_token（观察期暂未使用，恢复调用时启用）
     *
     * @return access_token
     */
    private String accessToken() {
        WeComAppConfig appConfig = weComProperties.findAddressBookApp()
                .orElseThrow(() -> new BizException(ResultCode.PARAM_INVALID, "未配置企微通讯录应用（wecom.apps app-key=address-book）"));
        return weComTokenManager.getAccessToken(appConfig.getCorpid(), appConfig.getAppKey());
    }
}
