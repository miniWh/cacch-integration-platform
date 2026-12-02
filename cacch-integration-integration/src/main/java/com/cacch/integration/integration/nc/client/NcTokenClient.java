package com.cacch.integration.integration.nc.client;

import com.cacch.integration.common.config.nc.NcProperties;
import com.cacch.integration.common.constant.nc.NcTokenLogConstants;
import com.cacch.integration.common.constant.nc.NcTokenPathConstants;
import com.cacch.integration.integration.nc.client.dto.NcGetTokenReqData;
import com.cacch.integration.integration.nc.client.dto.NcGetTokenRequest;
import com.cacch.integration.integration.nc.client.dto.NcGetTokenResponse;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import org.springframework.stereotype.Component;

/**
 * 用友 NC Token 客户端
 *
 * @author hongfu_zhou@cacch.com
 */
@Component
public class NcTokenClient extends AbstractNcClient {

    /**
     * 构造器
     *
     * @param httpClient   HTTP 调用器
     * @param ncProperties NC 配置
     */
    public NcTokenClient(RestTemplateHttpClient httpClient, NcProperties ncProperties) {
        super(httpClient, ncProperties);
    }

    /**
     * 获取 Token
     *
     * @param usercode 用户编码，不可为空
     * @return Token 响应；code=200 且 success=true 表示成功
     * @throws com.cacch.integration.common.exception.BizException 调用失败、超时或网络异常时抛出
     */
    public NcGetTokenResponse getToken(String usercode) {
        NcGetTokenReqData reqData = new NcGetTokenReqData();
        reqData.setUsercode(usercode);

        NcGetTokenRequest request = new NcGetTokenRequest();
        request.setReqData(reqData);

        return post(NcTokenLogConstants.LOG_BIZ, NcTokenLogConstants.ACTION_GET_TOKEN,
                NcTokenPathConstants.GET_TOKEN_PATH, request, NcGetTokenResponse.class,
                "usercode=" + usercode);
    }
}
