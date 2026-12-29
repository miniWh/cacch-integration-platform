package com.cacch.integration.integration.wecom.client;

import com.cacch.integration.common.constant.wecom.WeComUserPathConstants;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import com.cacch.integration.integration.support.ThirdPartyHttpLogSupport;
import com.cacch.integration.integration.wecom.client.dto.user.WeComGetUserResponse;
import com.cacch.integration.integration.wecom.client.dto.user.WeComUserCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.user.WeComUserOperateResponse;
import com.cacch.integration.integration.wecom.client.dto.user.WeComUserUpdateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * 企业微信通讯录 HTTP 客户端
 *
 * <p>HTTP 通用调用统一由 {@link RestTemplateHttpClient} 承担。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComUserClient {

    private static final String BIZ = "WeComUser";
    private static final String ACTION = "读取成员详情";
    private static final String ACTION_CREATE = "创建成员";
    private static final String ACTION_UPDATE = "更新成员";
    private static final String ACTION_DELETE = "删除成员";

    private final RestTemplateHttpClient httpClient;

    /**
     * 读取成员详情
     */
    public WeComGetUserResponse getUser(String accessToken, String userid) {
        String encodedUserId = UriUtils.encodeQueryParam(userid, StandardCharsets.UTF_8);
        String url = String.format(WeComUserPathConstants.USER_GET, accessToken, encodedUserId);

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(org.springframework.http.MediaType.APPLICATION_JSON));

        WeComGetUserResponse response = httpClient.doGet(url, headers, BIZ, ACTION, WeComGetUserResponse.class);

        // ThirdPartyHttpLogSupport 出入参日志已由 RestTemplateHttpClient 统一输出
        ThirdPartyHttpLogSupport.logRequest(BIZ, ACTION, url, ThirdPartyHttpLogSupport.queryParams("userid", userid));
        return response;
    }

    /**
     * 创建成员
     *
     * @param accessToken 通讯录应用 access_token
     * @param request     创建成员请求
     * @return 企微响应（errcode 0 表示成功）
     */
    public WeComUserOperateResponse createUser(String accessToken, WeComUserCreateRequest request) {
        String url = String.format(WeComUserPathConstants.USER_CREATE, accessToken);
        return httpClient.doPostOrPut(HttpMethod.POST, url, request, jsonHeaders(), BIZ, ACTION_CREATE, WeComUserOperateResponse.class);
    }

    /**
     * 更新成员
     *
     * @param accessToken 通讯录应用 access_token
     * @param request     更新成员请求
     * @return 企微响应（errcode 0 表示成功）
     */
    public WeComUserOperateResponse updateUser(String accessToken, WeComUserUpdateRequest request) {
        String url = String.format(WeComUserPathConstants.USER_UPDATE, accessToken);
        return httpClient.doPostOrPut(HttpMethod.POST, url, request, jsonHeaders(), BIZ, ACTION_UPDATE, WeComUserOperateResponse.class);
    }

    /**
     * 删除成员
     *
     * @param accessToken 通讯录应用 access_token
     * @param userid      成员 userid（工号）
     * @return 企微响应（errcode 0 表示成功）
     */
    public WeComUserOperateResponse deleteUser(String accessToken, String userid) {
        String encodedUserId = UriUtils.encodeQueryParam(userid, StandardCharsets.UTF_8);
        String url = String.format(WeComUserPathConstants.USER_DELETE, accessToken, encodedUserId);
        return httpClient.doGet(url, jsonHeaders(), BIZ, ACTION_DELETE, WeComUserOperateResponse.class);
    }

    /**
     * 构造 JSON 请求头
     *
     * @return 请求头
     */
    private HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(org.springframework.http.MediaType.APPLICATION_JSON));
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        return headers;
    }
}
