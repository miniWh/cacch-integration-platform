package com.cacch.integration.service.hongtu.api.impl;

import com.cacch.integration.common.constant.hongtu.HongtuOrgLogConstants;
import com.cacch.integration.common.event.hongtu.HongtuOrgTreeQueryFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.hongtu.client.HongtuOrgClient;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgInfo;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgTreeQueryRequest;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgTreeQueryResponse;
import com.cacch.integration.service.hongtu.api.IHongtuOrgService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

/**
 * 鸿图（旷视）组织服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HongtuOrgServiceImpl implements IHongtuOrgService {

    private static final String BIZ = HongtuOrgLogConstants.LOG_BIZ;

    private final HongtuOrgClient hongtuOrgClient;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public List<HongtuOrgInfo> queryOrgTree(String orgName) {
        String trimmedOrgName = StringUtils.hasText(orgName) ? orgName.trim() : null;
        try {
            HongtuOrgTreeQueryRequest request = new HongtuOrgTreeQueryRequest();
            request.setOrgName(trimmedOrgName);

            HongtuOrgTreeQueryResponse response = hongtuOrgClient.queryOrgTree(request);
            if (response == null || !response.isSuccess()) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, "鸿图组织树查询失败：" + resolveFailReason(response));
            }
            List<HongtuOrgInfo> orgList = response.getData() == null ? Collections.emptyList() : response.getData();
            log.info("【{}】{}成功, orgName={}, size={}", BIZ, HongtuOrgLogConstants.ACTION_ORG_TREE_QUERY,
                    trimmedOrgName == null ? "全部" : trimmedOrgName, orgList.size());
            return orgList;
        } catch (BizException e) {
            log.error("【{}】{}终止, orgName={}, reason={}", BIZ, HongtuOrgLogConstants.ACTION_ORG_TREE_QUERY,
                    trimmedOrgName == null ? "全部" : trimmedOrgName, e.getMessage());
            applicationEventPublisher.publishEvent(new HongtuOrgTreeQueryFailedEvent(trimmedOrgName, e.getMessage()));
            throw e;
        }
    }

    /**
     * 解析失败原因：优先鸿图 msg，其次返回码
     *
     * @param response 查询响应，可为空
     * @return 失败原因描述
     */
    private String resolveFailReason(HongtuOrgTreeQueryResponse response) {
        if (response == null) {
            return "响应为空";
        }
        if (StringUtils.hasText(response.getMsg())) {
            return "code=" + response.getCode() + ", msg=" + response.getMsg();
        }
        return "code=" + response.getCode();
    }
}
