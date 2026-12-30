package com.cacch.integration.service.wecom.api.impl;

import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.exception.wecom.WeComDeptBizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.WeComDeptClient;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptDetailInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptDetailResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptIdInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptSimpleListResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.cacch.integration.service.wecom.api.IWeComDeptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.List;

/**
 * 企微通讯录部门服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeComDeptServiceImpl implements IWeComDeptService {

    private static final String BIZ = "WeComDept";

    private final WeComDeptClient weComDeptClient;

    @Override
    public WeComDeptCreateResponse createDept(String accessToken, WeComDeptCreateRequest request) {
        WeComDeptCreateResponse response = weComDeptClient.createDept(accessToken, request);
        assertWeComSuccess(response, "创建部门");
        if (response.getId() == null) {
            log.info("【{}】创建部门终止, 部门名称={}, reason=响应缺少部门 id", BIZ, request.getName());
            log.error("【{}】创建部门失败, 部门名称={}, reason=响应缺少部门 id", BIZ, request.getName());
            throw new BizException(ResultCode.INTEGRATION_ERROR, "企业微信创建部门响应缺少部门 id");
        }
        log.info("【{}】创建部门完成, 部门名称={}, wecomDeptId={}", BIZ, request.getName(), response.getId());
        return response;
    }

    @Override
    public WeComBaseResponse updateDept(String accessToken, WeComDeptUpdateRequest request) {
        WeComBaseResponse response = weComDeptClient.updateDept(accessToken, request);
        assertWeComSuccess(response, "更新部门");
        log.info("【{}】更新部门完成, wecomDeptId={}, 部门名称={}", BIZ, request.getId(), request.getName());
        return response;
    }

    @Override
    public WeComBaseResponse deleteDept(String accessToken, long wecomDeptId) {
        WeComBaseResponse response = weComDeptClient.deleteDept(accessToken, wecomDeptId);
        assertWeComSuccess(response, "删除部门");
        log.info("【{}】删除部门完成, wecomDeptId={}", BIZ, wecomDeptId);
        return response;
    }

    @Override
    public List<WeComDeptIdInfo> listDeptSimple(String accessToken, Long parentId) {
        WeComDeptSimpleListResponse response = weComDeptClient.listDeptId(accessToken, parentId);
        assertWeComSuccess(response, "获取子部门ID列表");
        List<WeComDeptIdInfo> departments = response.getDepartmentId();
        if (CollectionUtils.isEmpty(departments)) {
            log.info("【{}】获取子部门ID列表完成, parentId={}, 子部门数量=0", BIZ, parentId);
            return List.of();
        }
        log.info("【{}】获取子部门ID列表完成, parentId={}, 子部门数量={}", BIZ, parentId, departments.size());
        return departments;
    }

    @Override
    public WeComDeptDetailInfo getDept(String accessToken, long wecomDeptId) {
        WeComDeptDetailResponse response = weComDeptClient.getDept(accessToken, wecomDeptId);
        assertWeComSuccess(response, "获取部门详情");
        if (response.getDepartment() == null) {
            log.error("【{}】获取部门详情失败, wecomDeptId={}, reason=响应缺少 department 字段", BIZ, wecomDeptId);
            throw new BizException(ResultCode.INTEGRATION_ERROR, "企业微信获取部门详情响应缺少 department 字段");
        }
        log.info("【{}】获取部门详情完成, wecomDeptId={}, 部门名称={}", BIZ, wecomDeptId, response.getDepartment().getName());
        return response.getDepartment();
    }

    /**
     * 校验企微返回码，非成功码统一转换为携带 errcode 的业务异常
     *
     * @param response 企微响应
     * @param action   接口中文名称
     */
    private void assertWeComSuccess(WeComBaseResponse response, String action) {
        if (response == null) {
            log.info("【{}】{}终止, reason=响应为空", BIZ, action);
            log.error("【{}】{}失败, reason=响应为空", BIZ, action);
            throw new BizException(ResultCode.INTEGRATION_ERROR, String.format("企业微信%s响应为空", action));
        }
        if (!response.isSuccess()) {
            log.info("【{}】{}终止, errcode={}, reason={}", BIZ, action, response.getErrCode(), response.getErrMsg());
            log.error("【{}】{}失败, errcode={}, errmsg={}", BIZ, action, response.getErrCode(), response.getErrMsg());
            throw new WeComDeptBizException(response.getErrCode(), response.getErrMsg() == null ? "空" : response.getErrMsg());
        }
    }
}
