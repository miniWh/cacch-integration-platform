package com.cacch.integration.integration.hongtu.client;

import com.cacch.integration.common.config.hongtu.HongtuProperties;
import com.cacch.integration.common.constant.hongtu.HongtuPathConstants;
import com.cacch.integration.common.constant.hongtu.HongtuPersonLogConstants;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonQueryRequest;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonQueryResponse;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import org.springframework.stereotype.Component;

/**
 * 鸿图（旷视）人员域 HTTP 客户端 — 人员类所有接口调用的聚合类
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class HongtuPersonClient extends AbstractHongtuClient {

    /**
     * 构造器
     *
     * @param httpClient       HTTP 调用器
     * @param hongtuProperties 鸿图配置
     */
    public HongtuPersonClient(RestTemplateHttpClient httpClient, HongtuProperties hongtuProperties) {
        super(httpClient, hongtuProperties);
    }

    /**
     * 根据 uuid 返回人员信息
     *
     * @param request 查询请求，uuid 必填
     * @return 人员信息响应；业务成功以 {@link HongtuPersonQueryResponse#isSuccess()} 判定
     * @throws com.cacch.integration.common.exception.BizException 配置缺失、调用超时或网络异常时抛出
     */
    public HongtuPersonQueryResponse queryPerson(HongtuPersonQueryRequest request) {
        String bizKey = "uuid=" + request.getUuid();
        return post(HongtuPersonLogConstants.LOG_BIZ, HongtuPersonLogConstants.ACTION_PERSON_QUERY,
                HongtuPathConstants.PERSON_QUERY_PATH, request, HongtuPersonQueryResponse.class, bizKey);
    }
}
