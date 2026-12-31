package com.cacch.integration.integration.hongtu.client;

import com.cacch.integration.common.config.hongtu.HongtuProperties;
import com.cacch.integration.common.constant.hongtu.HongtuOrgLogConstants;
import com.cacch.integration.common.constant.hongtu.HongtuPathConstants;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgTreeQueryRequest;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgTreeQueryResponse;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import org.springframework.stereotype.Component;

/**
 * 鸿图（旷视）组织域 HTTP 客户端 — 组织类所有接口调用的聚合类
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class HongtuOrgClient extends AbstractHongtuClient {

    /**
     * 构造器
     *
     * @param httpClient       HTTP 调用器
     * @param hongtuProperties 鸿图配置
     */
    public HongtuOrgClient(RestTemplateHttpClient httpClient, HongtuProperties hongtuProperties) {
        super(httpClient, hongtuProperties);
    }

    /**
     * 查询组织树
     *
     * @param request 查询请求，orgName 为空表示全量查询
     * @return 组织树响应（扁平列表）；业务成功以 {@link HongtuOrgTreeQueryResponse#isSuccess()} 判定
     * @throws com.cacch.integration.common.exception.BizException 配置缺失、调用超时或网络异常时抛出
     */
    public HongtuOrgTreeQueryResponse queryOrgTree(HongtuOrgTreeQueryRequest request) {
        String bizKey = "orgName=" + (request == null || request.getOrgName() == null ? "全部" : request.getOrgName());
        return post(HongtuOrgLogConstants.LOG_BIZ, HongtuOrgLogConstants.ACTION_ORG_TREE_QUERY,
                HongtuPathConstants.ORG_TREE_PATH, request, HongtuOrgTreeQueryResponse.class, bizKey);
    }
}
