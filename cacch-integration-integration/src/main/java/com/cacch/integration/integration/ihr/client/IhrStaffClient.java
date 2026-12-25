package com.cacch.integration.integration.ihr.client;

import com.cacch.integration.common.config.ihr.IhrProperties;
import com.cacch.integration.common.constant.ihr.IhrPathConstants;
import com.cacch.integration.common.constant.ihr.IhrStaffConstants;
import com.cacch.integration.common.constant.ihr.IhrStaffLogConstants;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBooleanResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffDetailV2Response;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffEducationCreateV2Request;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffIdsResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffModificationsResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffUpdateBasicInfoRequest;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.Collections;

/**
 * IHR 员工域 HTTP 客户端 — 员工类所有接口调用的聚合类
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IhrStaffClient {

    private static final String BIZ = IhrStaffLogConstants.LOG_BIZ;
    private static final String ACTION_STAFF_IDS_LIST = IhrStaffLogConstants.buildAction("获取员工ID清单");
    private static final String ACTION_STAFF_BASIC = IhrStaffLogConstants.buildAction("获取员工基本信息");
    private static final String ACTION_STAFF_ADDITIONS = IhrStaffLogConstants.buildAction("获取当日新增员工ID清单");
    private static final String ACTION_STAFF_MODIFICATIONS = IhrStaffLogConstants.buildAction("获取当日更新员工ID清单V2");
    private static final String ACTION_UPDATE_BASIC = IhrStaffLogConstants.buildAction("修改员工基础信息");
    private static final String ACTION_EDUCATION_CREATE_V2 = IhrStaffLogConstants.buildAction("创建教育经历v2");
    private static final String ACTION_STAFF_DETAIL_V2 = IhrStaffLogConstants.buildAction("获取员工信息详情V2");

    /**
     * 静态 ObjectMapper —— 将原始响应报文反序列化为 {@link IhrStaffBasicResponse}
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final RestTemplateHttpClient httpClient;
    private final IhrProperties ihrProperties;

    /**
     * 单页拉取员工 ID 清单（全量接口）
     *
     * @param accessToken iHR access_token
     * @param staffStatus 员工状态过滤，取值 {@link IhrStaffConstants#STAFF_STATUS_IN_SERVICE}（在职）
     *                    / {@link IhrStaffConstants#STAFF_STATUS_QUIT}（离职）；传 null 或空字符串查全部状态
     * @param pageNo      拉取页码（从 1 起）
     * @return iHR 原始响应体；业务成功以 {@link IhrStaffIdsResponse#isSuccess()} 判定
     * @throws RestClientException HTTP 调用异常时抛出
     */
    public IhrStaffIdsResponse fetchStaffIdsPage(String accessToken, String staffStatus, Integer pageNo) {
        StringBuilder urlBuilder = new StringBuilder(ihrProperties.getBaseUrl() + IhrPathConstants.STAFF_IDS_LIST_PATH);
        char sep = '?';
        if (staffStatus != null && !staffStatus.isEmpty()) {
            urlBuilder.append(sep).append("staffStatus=").append(staffStatus);
            sep = '&';
        }
        if (pageNo != null && pageNo >= 1) {
            urlBuilder.append(sep).append("pageNo=").append(pageNo);
        }
        String fullUrl = urlBuilder.toString();
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_IDS_LIST, fullUrl);

        HttpHeaders headers = buildHeaders(accessToken);

        IhrStaffIdsResponse body = httpClient.doGet(fullUrl, headers, BIZ, ACTION_STAFF_IDS_LIST,
                IhrStaffIdsResponse.class);

        if (body.isSuccess()) {
            int size = body.getData() == null || body.getData().getDataList() == null
                    ? 0 : body.getData().getDataList().size();
            log.info("【{}】{}成功, code=0, pageNo={}, 本页条数={}", BIZ, ACTION_STAFF_IDS_LIST, pageNo, size);
        } else {
            log.info("【{}】{}终止, code={}, message={}", BIZ, ACTION_STAFF_IDS_LIST, body.getCode(), body.getMessage());
        }
        return body;
    }

    /**
     * 单页拉取指定日期新增的员工 ID 清单
     *
     * @param accessToken iHR access_token
     * @param date        拉取日期（新增是员工在 iHR 的创建时间在此日期；传 null 默认当天）
     * @param pageNo      拉取页码（从 1 起）
     * @return iHR 原始响应体；dataList 为 staffId 字符串列表
     * @throws RestClientException HTTP 调用异常时抛出
     */
    public IhrStaffIdsResponse fetchAddedStaffIdsPage(String accessToken, LocalDate date, Integer pageNo) {
        StringBuilder urlBuilder = new StringBuilder(ihrProperties.getBaseUrl() + IhrPathConstants.STAFF_ADDITIONS_PATH);
        char sep = '?';
        if (date != null) {
            urlBuilder.append(sep).append("date=").append(date);
            sep = '&';
        }
        if (pageNo != null && pageNo >= 1) {
            urlBuilder.append(sep).append("pageNo=").append(pageNo);
        }
        String fullUrl = urlBuilder.toString();
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_ADDITIONS, fullUrl);

        HttpHeaders headers = buildHeaders(accessToken);

        IhrStaffIdsResponse body = httpClient.doGet(fullUrl, headers, BIZ, ACTION_STAFF_ADDITIONS, IhrStaffIdsResponse.class);

        if (body.isSuccess()) {
            int size = body.getData() == null || body.getData().getDataList() == null
                    ? 0 : body.getData().getDataList().size();
            log.info("【{}】{}成功, code=0, date={}, pageNo={}, 本页条数={}", BIZ, ACTION_STAFF_ADDITIONS, date, pageNo, size);
        } else {
            log.info("【{}】{}终止, code={}, message={}", BIZ, ACTION_STAFF_ADDITIONS, body.getCode(), body.getMessage());
        }
        return body;
    }

    /**
     * 单页拉取指定日期更新的员工 ID 清单
     *
     * @param accessToken iHR access_token
     * @param date        拉取日期（yyyy-MM-dd，更新是员工在 iHR 的最后修改时间在此日期及之后；传 null 默认当天）
     * @param staffStatus 员工状态过滤：{@link IhrStaffConstants#STAFF_STATUS_IN_SERVICE}（在职）
     *                    / {@link IhrStaffConstants#STAFF_STATUS_QUIT}（离职）；不传默认 IN_SERVICE
     * @param pageNo      拉取页码（从 1 起）
     * @return iHR 原始响应体；dataList 为 {@code [{staffId, lastUpdate}]} 列表，lastUpdate 为秒级时间戳
     * @throws RestClientException HTTP 调用异常时抛出
     */
    public IhrStaffModificationsResponse fetchModificationsPage(String accessToken, LocalDate date,
                                                                String staffStatus, Integer pageNo) {
        StringBuilder urlBuilder = new StringBuilder(ihrProperties.getBaseUrl() + IhrPathConstants.STAFF_MODIFICATIONS_PATH);
        char sep = '?';
        if (date != null) {
            urlBuilder.append(sep).append("date=").append(date);
            sep = '&';
        }
        if (staffStatus != null && !staffStatus.isEmpty()) {
            urlBuilder.append(sep).append("staffStatus=").append(staffStatus);
            sep = '&';
        }
        if (pageNo != null && pageNo >= 1) {
            urlBuilder.append(sep).append("pageNo=").append(pageNo);
        }
        String fullUrl = urlBuilder.toString();
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_MODIFICATIONS, fullUrl);

        HttpHeaders headers = buildHeaders(accessToken);

        IhrStaffModificationsResponse body = httpClient.doGet(fullUrl, headers, BIZ, ACTION_STAFF_MODIFICATIONS,
                IhrStaffModificationsResponse.class);

        if (body.isSuccess()) {
            int size = body.getData() == null || body.getData().getDataList() == null
                    ? 0 : body.getData().getDataList().size();
            log.info("【{}】{}成功, code=0, date={}, staffStatus={}, pageNo={}, 本页条数={}",
                    BIZ, ACTION_STAFF_MODIFICATIONS, date, staffStatus, pageNo, size);
        } else {
            log.info("【{}】{}终止, code={}, message={}", BIZ, ACTION_STAFF_MODIFICATIONS, body.getCode(), body.getMessage());
        }
        return body;
    }

    /**
     * 按 staffId 查询单个员工的基本信息
     *
     * @param accessToken iHR access_token
     * @param staffId     员工 ID（iHR 返回的 UUID，最大 36 位）
     * @return iHR 原始响应体（含 rawJson 原文）；业务成功以 {@link IhrStaffBasicResponse#isSuccess()} 判定
     * @throws RestClientException HTTP 调用异常或响应体反序列化失败时抛出
     */
    public IhrStaffBasicResponse fetchStaffBasic(String accessToken, String staffId) {
        String fullUrl = ihrProperties.getBaseUrl() + String.format(IhrPathConstants.STAFF_BASIC_PATH, staffId);
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_BASIC, fullUrl);

        HttpHeaders headers = buildHeaders(accessToken);

        String rawBody = httpClient.doGet(fullUrl, headers, BIZ, ACTION_STAFF_BASIC, String.class);

        IhrStaffBasicResponse body;
        try {
            body = MAPPER.readValue(rawBody, IhrStaffBasicResponse.class);
        } catch (Exception e) {
            log.info("【{}】{}终止, reason=响应体反序列化失败", BIZ, ACTION_STAFF_BASIC);
            log.error("【{}】{} 响应体反序列化失败", BIZ, ACTION_STAFF_BASIC, e);
            throw new RestClientException(BIZ + " " + ACTION_STAFF_BASIC + " 响应体反序列化失败: " + e.getMessage(), e);
        }
        body.setRawJson(rawBody);

        if (body.isSuccess()) {
            boolean hasData = body.getData() != null;
            log.info("【{}】{}成功, code=0, staffId={}, hasData={}", BIZ, ACTION_STAFF_BASIC, staffId, hasData);
        } else {
            log.info("【{}】{}终止, code={}, message={}", BIZ, ACTION_STAFF_BASIC, body.getCode(), body.getMessage());
        }
        return body;
    }

    /**
     * 获取员工信息详情 V2
     *
     * @param accessToken iHR access_token
     * @param staffId     员工 ID（iHR 返回的 UUID，最大 36 位）
     * @return iHR 原始响应体（含 rawJson 原文）；业务成功以 {@link IhrStaffDetailV2Response#isSuccess()} 判定
     * @throws RestClientException HTTP 调用异常或响应体反序列化失败时抛出
     */
    public IhrStaffDetailV2Response fetchStaffDetailV2(String accessToken, String staffId) {
        String fullUrl = ihrProperties.getBaseUrl() + String.format(IhrPathConstants.STAFF_DETAIL_V2_PATH, staffId);
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_DETAIL_V2, fullUrl);

        HttpHeaders headers = buildHeaders(accessToken);
        String rawBody = httpClient.doGet(fullUrl, headers, BIZ, ACTION_STAFF_DETAIL_V2, String.class);

        IhrStaffDetailV2Response body;
        try {
            body = MAPPER.readValue(rawBody, IhrStaffDetailV2Response.class);
        } catch (Exception e) {
            log.info("【{}】{}终止, reason=响应体反序列化失败", BIZ, ACTION_STAFF_DETAIL_V2);
            log.error("【{}】{} 响应体反序列化失败", BIZ, ACTION_STAFF_DETAIL_V2, e);
            throw new RestClientException(BIZ + " " + ACTION_STAFF_DETAIL_V2 + " 响应体反序列化失败: " + e.getMessage(), e);
        }
        body.setRawJson(rawBody);

        if (body.isSuccess()) {
            boolean hasData = body.getData() != null;
            log.info("【{}】{}成功, code=0, staffId={}, hasData={}", BIZ, ACTION_STAFF_DETAIL_V2, staffId, hasData);
        } else {
            log.info("【{}】{}终止, staffId={}, code={}, message={}", BIZ, ACTION_STAFF_DETAIL_V2, staffId, body.getCode(), body.getMessage());
        }
        return body;
    }

    /**
     * 修改员工基础信息（紧急联系人等）
     *
     * @param accessToken iHR access_token
     * @param staffId     员工 ID（path）
     * @param requestBody 仅包含需更新字段；不传则不处理
     * @return iHR 原始响应
     */
    public IhrStaffBooleanResponse updateStaffBasicInfo(String accessToken, String staffId,
                                                        IhrStaffUpdateBasicInfoRequest requestBody) {
        String fullUrl = ihrProperties.getBaseUrl() + String.format(IhrPathConstants.STAFF_UPDATE_BASIC_PATH, staffId);
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_BASIC, fullUrl);
        HttpHeaders headers = buildJsonHeaders(accessToken);
        IhrStaffBooleanResponse body = httpClient.doPostOrPut(
                HttpMethod.PUT, fullUrl, requestBody, headers,
                BIZ, ACTION_UPDATE_BASIC, IhrStaffBooleanResponse.class);
        if (body != null && body.isSuccess()) {
            log.info("【{}】{}成功, staffId={}, data={}", BIZ, ACTION_UPDATE_BASIC, staffId, body.getData());
        } else {
            log.info("【{}】{}终止, staffId={}, code={}, message={}",
                    BIZ, ACTION_UPDATE_BASIC, staffId,
                    body == null ? "null" : body.getCode(),
                    body == null ? "空响应" : body.getMessage());
        }
        return body;
    }

    /**
     * 创建员工教育经历 v2
     *
     * @param accessToken iHR access_token
     * @param requestBody 教育经历请求体
     * @return iHR 原始响应
     */
    public IhrStaffBooleanResponse createEducationV2(String accessToken,
                                                     IhrStaffEducationCreateV2Request requestBody) {
        String fullUrl = ihrProperties.getBaseUrl() + IhrPathConstants.STAFF_EDUCATION_CREATE_V2_PATH;
        log.info("【{}】{}, 完整url={}", BIZ, ACTION_STAFF_BASIC, fullUrl);
        HttpHeaders headers = buildJsonHeaders(accessToken);
        IhrStaffBooleanResponse body = httpClient.doPostOrPut(
                HttpMethod.POST, fullUrl, requestBody, headers,
                BIZ, ACTION_EDUCATION_CREATE_V2, IhrStaffBooleanResponse.class);
        if (body != null && body.isSuccess()) {
            log.info("【{}】{}成功, staffId={}, data={}",
                    BIZ, ACTION_EDUCATION_CREATE_V2, requestBody.getStaffId(), body.getData());
        } else {
            log.info("【{}】{}终止, staffId={}, code={}, message={}",
                    BIZ, ACTION_EDUCATION_CREATE_V2, requestBody.getStaffId(),
                    body == null ? "null" : body.getCode(),
                    body == null ? "空响应" : body.getMessage());
        }
        return body;
    }

    /**
     * 构建通用请求头（Accept + Authorization Bearer）
     *
     * @param accessToken iHR access_token
     * @return HttpHeaders
     */
    private HttpHeaders buildHeaders(String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        return headers;
    }

    private HttpHeaders buildJsonHeaders(String accessToken) {
        HttpHeaders headers = buildHeaders(accessToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
