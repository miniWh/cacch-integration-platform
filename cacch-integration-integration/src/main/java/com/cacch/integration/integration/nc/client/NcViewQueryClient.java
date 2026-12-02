package com.cacch.integration.integration.nc.client;

import com.cacch.integration.common.config.nc.NcProperties;
import com.cacch.integration.common.constant.nc.NcViewQueryLogConstants;
import com.cacch.integration.common.constant.nc.NcPathConstants;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryRequest;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryResponse;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import org.springframework.stereotype.Component;

/**
 * 用友 NC 视图数据查询客户端
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class NcViewQueryClient extends AbstractNcClient {

    /**
     * 构造器
     *
     * @param httpClient   HTTP 调用器
     * @param ncProperties NC 配置
     */
    public NcViewQueryClient(RestTemplateHttpClient httpClient, NcProperties ncProperties) {
        super(httpClient, ncProperties);
    }

    /**
     * 查询视图数据
     *
     * @param request 查询请求（含 usercode、token、viewname、code 与分页参数）
     * @return 查询响应；success=true 表示成功
     * @throws com.cacch.integration.common.exception.BizException 调用失败、超时或网络异常时抛出
     */
    public NcViewQueryResponse query(NcViewQueryRequest request) {
        String bizKey = "usercode=" + request.getUsercode()
                + ", viewname=" + request.getViewname()
                + ", code=" + request.getCode();
        return post(NcViewQueryLogConstants.LOG_BIZ, NcViewQueryLogConstants.ACTION_QUERY,
                NcPathConstants.VIEW_QUERY_PATH, request, NcViewQueryResponse.class, bizKey);
    }
}
