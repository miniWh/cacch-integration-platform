package com.cacch.integration.service.nc.api.impl;

import com.cacch.integration.common.constant.nc.NcViewConstants;
import com.cacch.integration.common.event.nc.NcViewQueryFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.nc.client.NcViewQueryClient;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryData;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryRequest;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryResponse;
import com.cacch.integration.service.nc.api.INcTokenService;
import com.cacch.integration.service.nc.api.INcViewQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 用友 NC 视图数据查询服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NcViewQueryServiceImpl implements INcViewQueryService {

    private final NcViewQueryClient ncViewQueryClient;

    private final INcTokenService ncTokenService;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public NcViewQueryData query(String usercode, String viewname, String code, Integer pageNum, Integer pageSize) {
        validateParams(usercode, viewname, code);
        try {
            NcViewQueryRequest request = new NcViewQueryRequest();
            request.setUsercode(usercode);
            request.setToken(ncTokenService.getToken(usercode));
            request.setViewname(viewname);
            request.setCode(code);
            request.setPageNum(pageNum == null ? NcViewConstants.DEFAULT_PAGE_NUM : pageNum);
            request.setPageSize(pageSize == null ? NcViewConstants.DEFAULT_PAGE_SIZE : pageSize);

            NcViewQueryResponse response = ncViewQueryClient.query(request);
            if (response == null || !response.isSuccess()) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, "用友NC视图查询失败：" + resolveFailReason(response));
            }
            return response.getData();
        } catch (BizException e) {
            log.error("【NcViewQuery】查询终止, usercode={}, viewname={}, code={}, reason={}",
                    usercode, viewname, code, e.getMessage());
            applicationEventPublisher.publishEvent(new NcViewQueryFailedEvent(usercode, viewname, code, e.getMessage()));
            throw e;
        }
    }

    /**
     * 校验必填参数，校验不通过直接抛出，不触发三方调用
     *
     * @param usercode 用户编码
     * @param viewname 视图名称
     * @param code     客户编码
     * @throws BizException 参数为空时抛出
     */
    private void validateParams(String usercode, String viewname, String code) {
        if (!StringUtils.hasText(usercode)) {
            throw new BizException(ResultCode.PARAM_INVALID, "usercode 不能为空");
        }
        if (!StringUtils.hasText(viewname)) {
            throw new BizException(ResultCode.PARAM_INVALID, "viewname 不能为空");
        }
        if (!StringUtils.hasText(code)) {
            throw new BizException(ResultCode.PARAM_INVALID, "code 不能为空");
        }
    }

    /**
     * 解析失败原因
     *
     * @param response 查询响应，可为空
     * @return 失败原因描述
     */
    private String resolveFailReason(NcViewQueryResponse response) {
        if (response == null) {
            return "响应为空";
        }
        if (StringUtils.hasText(response.getErrMsg())) {
            return response.getErrMsg();
        }
        if (StringUtils.hasText(response.getMessage())) {
            return response.getMessage();
        }
        return "success=false";
    }
}
