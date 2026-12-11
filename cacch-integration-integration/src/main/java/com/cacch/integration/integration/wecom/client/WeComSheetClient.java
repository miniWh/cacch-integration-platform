package com.cacch.integration.integration.wecom.client;

import com.cacch.integration.common.constant.wecom.WeComSheetPathConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetBatchUpdateRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetBatchUpdateResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * 企业微信在线表格 HTTP 客户端
 *
 * <p>承载传统在线表格查询接口调用；access_token 内嵌在 URL query 参数中，
 * 由上层 Manager 解析应用配置后传入。HTTP 层异常统一转为 {@link BizException}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
public class WeComSheetClient extends AbstractWeComClient {

    private static final String BIZ = "企业微信在线表格";

    public WeComSheetClient(RestTemplateHttpClient httpClient) {
        super(httpClient);
    }

    /**
     * 获取在线表格子表行列信息
     *
     * @param accessToken 企微 access_token，不可为空
     * @param request     请求参数
     * @return 子表属性列表响应
     */
    public WeComSheetPropertiesResponse getSheetProperties(String accessToken, WeComSheetPropertiesRequest request) {
        String url = String.format(WeComSheetPathConstants.SHEET_PROPERTIES_URL, accessToken);
        return post(url, request, WeComSheetPropertiesResponse.class, "查询子表行列信息");
    }

    /**
     * 获取在线表格区域数据
     *
     * @param accessToken 企微 access_token，不可为空
     * @param request     请求参数
     * @return 区域数据响应
     */
    public WeComSheetRangeDataResponse getSheetRangeData(String accessToken, WeComSheetRangeDataRequest request) {
        String url = String.format(WeComSheetPathConstants.SHEET_RANGE_DATA_URL, accessToken);
        // 区域数据响应体较大，打印出参会导致日志量过大，仅关闭该接口的出参日志
        return post(url, request, WeComSheetRangeDataResponse.class, "查询区域数据", false);
    }

    /**
     * 修改在线表格内容（按区域批量写入单元格）
     *
     * @param accessToken 企微 access_token，不可为空
     * @param request     请求参数
     * @return 修改结果响应
     */
    public WeComSheetBatchUpdateResponse batchUpdate(String accessToken, WeComSheetBatchUpdateRequest request) {
        String url = String.format(WeComSheetPathConstants.SHEET_BATCH_UPDATE_URL, accessToken);
        return post(url, request, WeComSheetBatchUpdateResponse.class, "修改表格内容");
    }

    private <T> T post(String url, Object request, Class<T> responseType, String action) {
        return post(url, request, responseType, action, true);
    }

    private <T> T post(String url, Object request, Class<T> responseType, String action, boolean logResponseBody) {
        try {
            return postJson(url, request, responseType, BIZ, action, logResponseBody);
        } catch (RestClientException e) {
            log.error("【WeComSheet】{} HTTP 异常", action, e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "企业微信在线表格" + action + "超时", e);
        }
    }
}
