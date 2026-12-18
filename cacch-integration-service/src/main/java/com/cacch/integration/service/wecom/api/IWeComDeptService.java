package com.cacch.integration.service.wecom.api;

import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;

/**
 * 企微通讯录部门服务 — 部门创建 / 更新 / 删除
 *
 * <p>仅负责三方接口调用与失败转换，不承载重试与状态推进。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComDeptService {

    /**
     * 创建企微部门
     *
     * @param accessToken 通讯录应用 access_token
     * @param request     创建请求
     * @return 企微原始响应（含分配的部门 id）
     * @throws com.cacch.integration.common.exception.wecom.WeComDeptBizException 企微返回非成功码
     */
    WeComDeptCreateResponse createDept(String accessToken, WeComDeptCreateRequest request);

    /**
     * 更新企微部门
     *
     * @param accessToken 通讯录应用 access_token
     * @param request     更新请求
     * @return 企微原始响应
     * @throws com.cacch.integration.common.exception.wecom.WeComDeptBizException 企微返回非成功码
     */
    WeComBaseResponse updateDept(String accessToken, WeComDeptUpdateRequest request);

    /**
     * 删除企微部门
     *
     * @param accessToken 通讯录应用 access_token
     * @param wecomDeptId 企微部门 id
     * @return 企微原始响应
     * @throws com.cacch.integration.common.exception.wecom.WeComDeptBizException 企微返回非成功码
     */
    WeComBaseResponse deleteDept(String accessToken, long wecomDeptId);
}
