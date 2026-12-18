package com.cacch.integration.manager.mdm.support.wecom;

import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptDispatchLogConstants;
import com.cacch.integration.common.constant.mdm.MdmEventConstants;
import com.cacch.integration.common.constant.wecom.WeComDeptConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.exception.wecom.WeComDeptBizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptUpdateRequest;
import com.cacch.integration.manager.mdm.support.IDeptEventTargetHandler;
import com.cacch.integration.manager.mdm.support.model.TargetDispatchResult;
import com.cacch.integration.manager.wecom.api.IWeComTokenManager;
import com.cacch.integration.service.mdm.api.IMdmDeptEventDispatchService;
import com.cacch.integration.service.wecom.api.IWeComDeptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 企微通讯录下游处理器 — 部门新增 / 更新 / 停用同步
 *
 * <p>以 {@code mdm_dept} 当前行与 {@code mdm_dept_target_ref} 为事实来源，
 * 不解析事件 payload；下游映射缺失视场景决定可重试或直接成功。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComDeptEventHandler implements IDeptEventTargetHandler {

    private static final String BIZ = MdmDeptDispatchLogConstants.LOG_BIZ;

    private final IWeComDeptService weComDeptService;

    private final IMdmDeptEventDispatchService mdmDeptEventDispatchService;

    private final IWeComTokenManager weComTokenManager;

    private final WeComProperties weComProperties;

    @Override
    public String targetSysCode() {
        return MdmDeptDispatchConstants.TARGET_SYS_WECOM;
    }

    @Override
    public TargetDispatchResult dispatch(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery) {
        String targetId = mdmDeptEventDispatchService.findTargetId(dept.getId(), targetSysCode());
        try {
            String accessToken = accessToken();
            if (MdmEventConstants.EVENT_TYPE_DISABLE.equals(delivery.getEventType())) {
                return disable(dept, targetId, accessToken);
            }
            if (targetId == null && !MdmEventConstants.EVENT_TYPE_CREATE.equals(delivery.getEventType())) {
                log.info("【{}】投递终止, deptId={}, 事件类型={}, reason=缺少企微部门映射", BIZ, dept.getId(), delivery.getEventType());
                return TargetDispatchResult.retry("缺少企微部门映射, deptId=" + dept.getId());
            }
            if (targetId == null) {
                return create(dept, accessToken);
            }
            // 已存在映射时新增事件按更新收敛，保证重复投递幂等
            return update(dept, targetId, accessToken);
        } catch (WeComDeptBizException e) {
            return classifyBizException(dept, delivery, e.getErrCode(), e.getMessage());
        } catch (BizException e) {
            log.info("【{}】投递终止, deptId={}, 事件类型={}, reason={}", BIZ, dept.getId(), delivery.getEventType(), e.getMessage());
            return TargetDispatchResult.retry(e.getMessage());
        } catch (Exception e) {
            log.error("【{}】投递异常, deptId={}, 事件类型={}", BIZ, dept.getId(), delivery.getEventType(), e);
            return TargetDispatchResult.retry("投递异常: " + e.getMessage());
        }
    }

    /**
     * 创建企微部门并回写下游映射
     *
     * @param dept        部门主档
     * @param accessToken 通讯录应用 token
     * @return 处理结果
     */
    private TargetDispatchResult create(MdmDeptDO dept, String accessToken) {
        TargetDispatchResult invalid = validateDept(dept);
        if (invalid != null) {
            return invalid;
        }
        Long parentWecomId = resolveParent(dept);
        if (parentWecomId == null) {
            log.info("【{}】创建终止, deptId={}, reason=父部门未同步", BIZ, dept.getId());
            return TargetDispatchResult.retry("父部门尚未同步, parentDeptId=" + dept.getParentDeptId());
        }
        WeComDeptCreateRequest request = new WeComDeptCreateRequest();
        request.setName(dept.getDeptName());
        request.setParentId(parentWecomId);
        request.setOrder(resolveOrder(dept));
        long wecomDeptId = weComDeptService.createDept(accessToken, request);
        mdmDeptEventDispatchService.saveTargetRef(dept.getId(), targetSysCode(), String.valueOf(wecomDeptId));
        log.info("【{}】创建完成, deptId={}, deptName={}, wecomDeptId={}", BIZ, dept.getId(), dept.getDeptName(), wecomDeptId);
        return TargetDispatchResult.ok();
    }

    /**
     * 更新企微部门
     *
     * @param dept        部门主档
     * @param targetId    企微部门 id
     * @param accessToken 通讯录应用 token
     * @return 处理结果
     */
    private TargetDispatchResult update(MdmDeptDO dept, String targetId, String accessToken) {
        TargetDispatchResult invalid = validateDept(dept);
        if (invalid != null) {
            return invalid;
        }
        Long wecomDeptId = parseTargetId(targetId);
        if (wecomDeptId == null) {
            log.info("【{}】更新终止, deptId={}, reason=下游部门ID非法, targetId={}", BIZ, dept.getId(), targetId);
            return TargetDispatchResult.businessFail("企微部门ID非法, targetId=" + targetId);
        }
        Long parentWecomId = resolveParent(dept);
        if (parentWecomId == null) {
            log.info("【{}】更新终止, deptId={}, reason=父部门未同步", BIZ, dept.getId());
            return TargetDispatchResult.retry("父部门尚未同步, parentDeptId=" + dept.getParentDeptId());
        }
        WeComDeptUpdateRequest request = new WeComDeptUpdateRequest();
        request.setId(wecomDeptId);
        request.setName(dept.getDeptName());
        request.setParentId(parentWecomId);
        request.setOrder(resolveOrder(dept));
        weComDeptService.updateDept(accessToken, request);
        log.info("【{}】更新完成, deptId={}, deptName={}, wecomDeptId={}", BIZ, dept.getId(), dept.getDeptName(), wecomDeptId);
        return TargetDispatchResult.ok();
    }

    /**
     * 删除企微部门并清理下游映射
     *
     * <p>无映射说明从未同步成功，直接视为完成；企微侧约束导致的删除失败按业务失败告警，
     * 但仍参与下一轮投递。</p>
     *
     * @param dept        部门主档
     * @param targetId    企微部门 id
     * @param accessToken 通讯录应用 token
     * @return 处理结果
     */
    private TargetDispatchResult disable(MdmDeptDO dept, String targetId, String accessToken) {
        if (targetId == null) {
            log.info("【{}】停用终止, deptId={}, reason=无企微映射, 视为已同步", BIZ, dept.getId());
            return TargetDispatchResult.ok();
        }
        Long wecomDeptId = parseTargetId(targetId);
        if (wecomDeptId == null) {
            mdmDeptEventDispatchService.removeTargetRef(dept.getId(), targetSysCode());
            log.info("【{}】停用完成, deptId={}, reason=下游部门ID非法, 已清理映射", BIZ, dept.getId());
            return TargetDispatchResult.ok();
        }
        weComDeptService.deleteDept(accessToken, wecomDeptId);
        mdmDeptEventDispatchService.removeTargetRef(dept.getId(), targetSysCode());
        log.info("【{}】停用完成, deptId={}, wecomDeptId={}", BIZ, dept.getId(), wecomDeptId);
        return TargetDispatchResult.ok();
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
     * 翻译父部门企微 id
     *
     * @param dept 部门主档
     * @return 企微父部门 id；父部门尚未同步返回 null
     */
    private Long resolveParent(MdmDeptDO dept) {
        if (dept.getParentDeptId() == null) {
            return WeComDeptConstants.ROOT_DEPT_ID;
        }
        String parentTargetId = mdmDeptEventDispatchService.findTargetId(dept.getParentDeptId(), targetSysCode());
        if (parentTargetId == null) {
            return null;
        }
        return parseTargetId(parentTargetId);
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
     * 解析下游实体 id 文本
     *
     * @param targetId 下游实体 id 文本
     * @return 数值 id；非法返回 null
     */
    private Long parseTargetId(String targetId) {
        try {
            return Long.valueOf(targetId);
        } catch (NumberFormatException e) {
            return null;
        }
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
     * 获取通讯录应用 access_token
     *
     * @return access_token
     */
    private String accessToken() {
        WeComAppConfig appConfig = weComProperties.findAddressBookApp()
                .orElseThrow(() -> new BizException(ResultCode.PARAM_INVALID, "未配置企微通讯录应用（wecom.apps app-key=address-book）"));
        return weComTokenManager.getAccessToken(appConfig.getCorpid(), appConfig.getAppKey());
    }
}
