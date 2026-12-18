package com.cacch.integration.integration.wecom.client;

import com.cacch.integration.common.constant.wecom.WeComDeptPathConstants;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * 企微通讯录部门 HTTP 客户端
 *
 * <p>覆盖部门创建、更新、删除三个接口；HTTP 通用调用统一由
 * {@link RestTemplateHttpClient} 承担，出入参日志由其脱敏输出。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
public class WeComDeptClient extends AbstractWeComClient {

    private static final String BIZ = "WeComDept";

    /**
     * 构造器注入 HTTP 客户端
     *
     * @param httpClient 通用 HTTP 客户端
     */
    public WeComDeptClient(RestTemplateHttpClient httpClient) {
        super(httpClient);
    }

    /**
     * 创建部门
     *
     * @param accessToken 通讯录应用 access_token
     * @param request     创建请求
     * @return 创建响应（含企微分配的部门 id）
     */
    public WeComDeptCreateResponse createDept(String accessToken, WeComDeptCreateRequest request) {
        String url = String.format(WeComDeptPathConstants.DEPARTMENT_CREATE, accessToken);
        return postJson(url, request, WeComDeptCreateResponse.class, BIZ, "创建部门");
    }

    /**
     * 更新部门
     *
     * @param accessToken 通讯录应用 access_token
     * @param request     更新请求
     * @return 企微基础响应
     */
    public WeComBaseResponse updateDept(String accessToken, WeComDeptUpdateRequest request) {
        String url = String.format(WeComDeptPathConstants.DEPARTMENT_UPDATE, accessToken);
        return postJson(url, request, WeComBaseResponse.class, BIZ, "更新部门");
    }

    /**
     * 删除部门
     *
     * @param accessToken 通讯录应用 access_token
     * @param wecomDeptId 企微部门 id
     * @return 企微基础响应
     */
    public WeComBaseResponse deleteDept(String accessToken, long wecomDeptId) {
        String url = String.format(WeComDeptPathConstants.DEPARTMENT_DELETE, accessToken, wecomDeptId);
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        return httpClient.doGet(url, headers, BIZ, "删除部门", WeComBaseResponse.class);
    }
}
