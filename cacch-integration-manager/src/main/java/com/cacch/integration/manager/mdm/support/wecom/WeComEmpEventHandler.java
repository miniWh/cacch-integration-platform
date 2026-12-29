package com.cacch.integration.manager.mdm.support.wecom;

import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpDispatchLogConstants;
import com.cacch.integration.common.constant.wecom.WeComConstants;
import com.cacch.integration.common.constant.wecom.WeComUserConstants;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;
import com.cacch.integration.integration.wecom.client.WeComUserClient;
import com.cacch.integration.integration.wecom.client.dto.user.WeComUserCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.user.WeComUserOperateResponse;
import com.cacch.integration.integration.wecom.client.dto.user.WeComUserUpdateRequest;
import com.cacch.integration.manager.wecom.api.IWeComTokenManager;
import com.cacch.integration.service.mdm.api.IMdmEmpEventDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 人员变更事件企微成员推送处理器
 *
 * <p>按事件类型映射动作：入职 / 再入职 → 创建，离职 → 删除，调岗 / 属性更新 → 更新。
 * 语义冲突自动降级：创建遇「成员已存在」改调更新，更新遇「成员不存在」改调创建，
 * 删除遇「成员不存在」视为成功（幂等）。部门取主任职映射后的企微部门 ID。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComEmpEventHandler {

    private static final String BIZ = MdmEmpDispatchLogConstants.LOG_BIZ;

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private static final String FIELD_USERID = "userid";
    private static final String FIELD_NAME = "name";
    private static final String FIELD_MOBILE = "mobile";
    private static final String FIELD_POSITION = "position";
    private static final String FIELD_GENDER = "gender";
    private static final String FIELD_ALIAS = "alias";
    private static final String FIELD_ENABLE = "enable";
    private static final String FIELD_DIRECT_LEADER = "direct_leader";

    private final IMdmEmpEventDispatchService mdmEmpEventDispatchService;

    private final WeComUserClient weComUserClient;

    private final IWeComTokenManager weComTokenManager;

    private final WeComProperties weComProperties;

    /**
     * 推送单条明细到企微通讯录
     *
     * @param delivery 投递明细
     * @return 推送结果
     */
    public PushOutcome push(MdmEmpEventDeliveryDO delivery) {
        String action = resolveAction(delivery.getEventType());
        JsonNode body = parse(delivery.getRequestBody());
        String userId = value(body, FIELD_USERID);
        if (!StringUtils.hasText(userId)) {
            return PushOutcome.fail(action, "userid(工号)为空, empId=" + delivery.getEmpId());
        }
        String accessToken;
        try {
            accessToken = accessToken();
        } catch (Exception e) {
            return PushOutcome.fail(action, "获取企微access_token失败: " + e.getMessage());
        }
        if (MdmEmpDispatchConstants.ACTION_DELETE.equals(action)) {
            return delete(accessToken, userId, action);
        }
        Long weComDeptId = resolveWeComDeptId(delivery.getEmpId());
        if (weComDeptId == null) {
            return PushOutcome.fail(action, "主任职部门未映射企微部门ID, empId=" + delivery.getEmpId());
        }
        WeComUserCreateRequest request = buildRequest(delivery.getEmpId(), body, userId, weComDeptId);
        if (MdmEmpDispatchConstants.ACTION_CREATE.equals(action)) {
            return createWithFallback(accessToken, request, action);
        }
        return updateWithFallback(accessToken, request, action);
    }

    /**
     * 创建成员，遇「成员已存在」降级为更新
     *
     * @param accessToken 企微 access_token
     * @param request     创建请求
     * @param action      原始动作
     * @return 推送结果
     */
    private PushOutcome createWithFallback(String accessToken, WeComUserCreateRequest request, String action) {
        WeComUserOperateResponse response = weComUserClient.createUser(accessToken, request);
        if (isSuccess(response)) {
            return PushOutcome.ok(action, toJson(response));
        }
        if (isUserAlreadyExist(response)) {
            log.info("【{}】创建降级为更新, userid={}, errcode={}", BIZ, request.getUserId(), response.getErrCode());
            WeComUserOperateResponse updateResponse = weComUserClient.updateUser(accessToken, toUpdateRequest(request));
            return isSuccess(updateResponse)
                    ? PushOutcome.ok(action + "_FALLBACK_UPDATE", toJson(updateResponse))
                    : PushOutcome.fail(action, message(updateResponse));
        }
        return PushOutcome.fail(action, message(response));
    }

    /**
     * 更新成员，遇「成员不存在」降级为创建
     *
     * @param accessToken 企微 access_token
     * @param request     更新请求
     * @param action      原始动作
     * @return 推送结果
     */
    private PushOutcome updateWithFallback(String accessToken, WeComUserCreateRequest request, String action) {
        WeComUserOperateResponse response = weComUserClient.updateUser(accessToken, toUpdateRequest(request));
        if (isSuccess(response)) {
            return PushOutcome.ok(action, toJson(response));
        }
        if (isUserNotExist(response)) {
            log.info("【{}】更新降级为创建, userid={}, errcode={}", BIZ, request.getUserId(), response.getErrCode());
            WeComUserOperateResponse createResponse = weComUserClient.createUser(accessToken, request);
            return isSuccess(createResponse)
                    ? PushOutcome.ok(action + "_FALLBACK_CREATE", toJson(createResponse))
                    : PushOutcome.fail(action, message(createResponse));
        }
        return PushOutcome.fail(action, message(response));
    }

    /**
     * 删除成员，遇「成员不存在」视为成功
     *
     * @param accessToken 企微 access_token
     * @param userId      成员 userid（工号）
     * @param action      原始动作
     * @return 推送结果
     */
    private PushOutcome delete(String accessToken, String userId, String action) {
        WeComUserOperateResponse response = weComUserClient.deleteUser(accessToken, userId);
        if (isSuccess(response)) {
            return PushOutcome.ok(action, toJson(response));
        }
        if (isUserNotExist(response)) {
            log.info("【{}】删除幂等, reason=成员不存在, userid={}, errcode={}", BIZ, userId, response.getErrCode());
            return PushOutcome.ok(action, toJson(response));
        }
        return PushOutcome.fail(action, message(response));
    }

    /**
     * 组装企微成员请求
     *
     * @param empId       人员主档 ID
     * @param body        拟推送参数
     * @param userId      成员 userid（工号）
     * @param weComDeptId 企微部门 ID
     * @return 创建请求（更新时转换为更新请求）
     */
    private WeComUserCreateRequest buildRequest(Long empId, JsonNode body, String userId, Long weComDeptId) {
        WeComUserCreateRequest request = new WeComUserCreateRequest();
        request.setUserId(userId);
        request.setName(value(body, FIELD_NAME));
        request.setMobile(value(body, FIELD_MOBILE));
        request.setDepartment(List.of(weComDeptId));
        request.setPosition(value(body, FIELD_POSITION));
        request.setGender(value(body, FIELD_GENDER));
        request.setAlias(value(body, FIELD_ALIAS));
        request.setDirectLeader(directLeaderValues(body));
        request.setEnable(parseEnable(value(body, FIELD_ENABLE)));
        log.info("【{}】推送参数组装完成, empId={}, userid={}, department={}", BIZ, empId, userId, weComDeptId);
        return request;
    }

    /**
     * 创建请求转换为更新请求（字段一致）
     *
     * @param source 创建请求
     * @return 更新请求
     */
    private WeComUserUpdateRequest toUpdateRequest(WeComUserCreateRequest source) {
        WeComUserUpdateRequest target = new WeComUserUpdateRequest();
        target.setUserId(source.getUserId());
        target.setName(source.getName());
        target.setMobile(source.getMobile());
        target.setDepartment(source.getDepartment());
        target.setPosition(source.getPosition());
        target.setGender(source.getGender());
        target.setAlias(source.getAlias());
        target.setDirectLeader(source.getDirectLeader());
        target.setEnable(source.getEnable());
        return target;
    }

    /**
     * 解析主任职部门对应的企微部门 ID
     *
     * @param empId 人员主档 ID
     * @return 企微部门 ID；未映射返回 null
     */
    private Long resolveWeComDeptId(Long empId) {
        Long deptId = mdmEmpEventDispatchService.findPrincipalDeptId(empId);
        String targetId = mdmEmpEventDispatchService.findWeComDeptId(deptId);
        if (!StringUtils.hasText(targetId)) {
            return null;
        }
        try {
            return Long.valueOf(targetId);
        } catch (NumberFormatException e) {
            log.warn("【{}】企微部门ID非法, empId={}, deptId={}, targetId={}", BIZ, empId, deptId, targetId);
            return null;
        }
    }

    /**
     * 事件类型映射企微动作
     *
     * @param eventType 事件类型
     * @return CREATE / UPDATE / DELETE
     */
    private String resolveAction(String eventType) {
        if ("HIRE".equals(eventType) || "REHIRE".equals(eventType)) {
            return MdmEmpDispatchConstants.ACTION_CREATE;
        }
        if ("LEAVE".equals(eventType)) {
            return MdmEmpDispatchConstants.ACTION_DELETE;
        }
        return MdmEmpDispatchConstants.ACTION_UPDATE;
    }

    /**
     * 获取通讯录应用 access_token
     *
     * @return access_token
     */
    private String accessToken() {
        WeComAppConfig appConfig = weComProperties.findAddressBookApp()
                .orElseThrow(() -> new IllegalStateException("未配置企微通讯录应用（wecom.apps app-key=address-book）"));
        return weComTokenManager.getAccessToken(appConfig.getCorpid(), appConfig.getAppKey());
    }

    /**
     * 判断企微响应是否成功
     *
     * @param response 企微响应
     * @return true 表示成功
     */
    private boolean isSuccess(WeComUserOperateResponse response) {
        return response != null && Integer.valueOf(WeComConstants.ERR_CODE_SUCCESS).equals(response.getErrCode());
    }

    /**
     * 判断是否为「成员已存在」
     *
     * @param response 企微响应
     * @return true 表示成员已存在
     */
    private boolean isUserAlreadyExist(WeComUserOperateResponse response) {
        return response != null && Integer.valueOf(WeComUserConstants.ERR_USER_ALREADY_EXIST).equals(response.getErrCode());
    }

    /**
     * 判断是否为「成员不存在」
     *
     * @param response 企微响应
     * @return true 表示成员不存在
     */
    private boolean isUserNotExist(WeComUserOperateResponse response) {
        return response != null && Integer.valueOf(WeComUserConstants.ERR_USER_NOT_EXIST).equals(response.getErrCode());
    }

    /**
     * 企微响应转错误描述
     *
     * @param response 企微响应
     * @return 错误描述
     */
    private String message(WeComUserOperateResponse response) {
        if (response == null) {
            return "企微响应为空";
        }
        return "errcode=" + response.getErrCode() + ", errmsg=" + response.getErrMsg();
    }

    /**
     * 解析拟推送参数
     *
     * @param json JSON 文本
     * @return JSON 节点；解析失败返回 null
     */
    private JsonNode parse(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            log.warn("【{}】拟推送参数解析失败, reason={}", BIZ, e.getMessage());
            return null;
        }
    }

    /**
     * 读取文本字段
     *
     * @param node  JSON 节点
     * @param field 字段名
     * @return 字段值；不存在返回 null
     */
    private String value(JsonNode node, String field) {
        JsonNode child = node == null ? null : node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        return child.isString() ? child.asString() : child.toString();
    }

    /**
     * 读取直属领导数组
     *
     * @param body 拟推送参数
     * @return 领导 userid 列表；不存在时返回空列表
     */
    private List<String> directLeaderValues(JsonNode body) {
        JsonNode child = body == null ? null : body.get(FIELD_DIRECT_LEADER);
        List<String> values = new ArrayList<>();
        if (child != null && child.isArray()) {
            child.forEach(item -> {
                if (!item.isNull()) {
                    values.add(item.isString() ? item.asString() : item.toString());
                }
            });
        }
        return values;
    }

    /**
     * 解析启用状态
     *
     * @param enable 文本取值
     * @return 1-启用（默认）；text 为 0 时返回 0
     */
    private Integer parseEnable(String enable) {
        return "0".equals(enable) ? 0 : 1;
    }

    /**
     * 企微响应转 JSON 文本
     *
     * @param response 企微响应
     * @return JSON 文本
     */
    private String toJson(WeComUserOperateResponse response) {
        try {
            return MAPPER.writeValueAsString(response);
        } catch (Exception e) {
            return "{\"errcode\":" + (response == null ? -1 : response.getErrCode()) + "}";
        }
    }

    /**
     * 推送结果
     *
     * @param success      是否成功
     * @param action       实际执行动作
     * @param responseBody 下游响应 JSON
     * @param error        失败原因
     */
    public record PushOutcome(boolean success, String action, String responseBody, String error) {

        /**
         * 构造成功结果
         *
         * @param action       实际执行动作
         * @param responseBody 下游响应 JSON
         * @return 推送结果
         */
        public static PushOutcome ok(String action, String responseBody) {
            return new PushOutcome(true, action, responseBody, null);
        }

        /**
         * 构造失败结果
         *
         * @param action 实际执行动作
         * @param error  失败原因
         * @return 推送结果
         */
        public static PushOutcome fail(String action, String error) {
            return new PushOutcome(false, action, null, error);
        }
    }
}
