package com.cacch.integration.service.wecom.api;

import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptDetailInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptIdInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;

import java.util.List;

/**
 * 企微通讯录部门服务 — 部门创建 / 更新 / 删除 / 查询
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

    /**
     * 获取子部门 ID 列表
     *
     * @param accessToken 通讯录应用 access_token
     * @param parentId    父部门 id；为 null 时不传该参数，返回全量组织架构
     * @return 子部门 ID 列表，无子部门时返回空列表
     * @throws com.cacch.integration.common.exception.wecom.WeComDeptBizException 企微返回非成功码
     */
    List<WeComDeptIdInfo> listDeptSimple(String accessToken, Long parentId);

    /**
     * 获取单个部门详情
     *
     * @param accessToken 通讯录应用 access_token
     * @param wecomDeptId 企微部门 id
     * @return 部门详情
     * @throws com.cacch.integration.common.exception.wecom.WeComDeptBizException 企微返回非成功码
     */
    WeComDeptDetailInfo getDept(String accessToken, long wecomDeptId);
}
