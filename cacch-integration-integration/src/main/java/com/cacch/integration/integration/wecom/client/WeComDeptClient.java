package com.cacch.integration.integration.wecom.client;

import com.cacch.integration.common.constant.wecom.WeComDeptPathConstants;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateRequest;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptCreateResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptDetailResponse;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptSimpleListResponse;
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
 * <p>覆盖部门创建、更新、删除、子部门 ID 列表查询与部门详情查询；HTTP 通用调用统一由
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

    /**
     * 获取子部门 ID 列表
     *
     * @param accessToken 通讯录应用 access_token
     * @param parentId    父部门 id；为 null 时不传该参数，返回全量组织架构
     * @return 子部门 ID 列表响应
     */
    public WeComDeptSimpleListResponse listDeptId(String accessToken, Long parentId) {
        String url = parentId == null
                ? String.format(WeComDeptPathConstants.DEPARTMENT_SIMPLE_LIST, accessToken)
                : String.format(WeComDeptPathConstants.DEPARTMENT_SIMPLE_LIST_BY_ID, accessToken, parentId);
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        return httpClient.doGet(url, headers, BIZ, "获取子部门ID列表", WeComDeptSimpleListResponse.class);
    }

    /**
     * 获取单个部门详情
     *
     * @param accessToken 通讯录应用 access_token
     * @param wecomDeptId 企微部门 id
     * @return 部门详情响应
     */
    public WeComDeptDetailResponse getDept(String accessToken, long wecomDeptId) {
        String url = String.format(WeComDeptPathConstants.DEPARTMENT_GET, accessToken, wecomDeptId);
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        return httpClient.doGet(url, headers, BIZ, "获取部门详情", WeComDeptDetailResponse.class);
    }
}
