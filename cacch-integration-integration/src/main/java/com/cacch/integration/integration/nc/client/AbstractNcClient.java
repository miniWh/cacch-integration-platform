package com.cacch.integration.integration.nc.client;

import com.cacch.integration.common.config.nc.NcProperties;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.nc.client.dto.NcBaseResponse;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 用友 NC 客户端抽象基类
 *
 * <p>统一承载：请求体序列化（与出站报文一致）、URL 拼接、
 * 通用响应空判断与异常兜底；出入参日志由 {@link RestTemplateHttpClient} 统一打印。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractNcClient {

    protected static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder().build();

    protected final RestTemplateHttpClient httpClient;
    protected final NcProperties ncProperties;

    /**
     * 发送 JSON POST 请求并解析为指定响应类型
     *
     * @param biz          日志业务标识，如 NcTokenLogConstants.LOG_BIZ
     * @param action       操作标识（日志用）
     * @param path         接口路径（以 / 开头）
     * @param body         请求体对象
     * @param responseType 响应类型 Class
     * @param bizKey       日志用业务键（如 usercode=xxx）
     * @param <T>          响应类型，须继承 {@link NcBaseResponse}
     * @return 解析后的响应体
     * @throws BizException base-url 未配置、序列化失败、调用超时或网络异常时抛出
     */
    protected <T extends NcBaseResponse<?>> T post(String biz, String action, String path, Object body,
                                                   Class<T> responseType, String bizKey) {
        String url = joinBase() + path;
        try {
            String bodyJson = OBJECT_MAPPER.writeValueAsString(body);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            return httpClient.doPostOrPut(HttpMethod.POST, url, bodyJson, headers, biz, action, responseType);
        } catch (BizException e) {
            throw e;
        } catch (RestClientException e) {
            log.info("【{}】{}终止, {}, reason={}", biz, action, bizKey, e.getMessage());
            log.error("【{}】{} HTTP 调用失败, {}", biz, action, bizKey, e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "用友NC" + action + "超时或网络异常", e);
        } catch (Exception e) {
            log.info("【{}】{}终止, {}, reason={}", biz, action, bizKey, e.getMessage());
            log.error("【{}】{} 处理失败, {}", biz, action, bizKey, e);
            throw new BizException(ResultCode.INTEGRATION_ERROR, "用友NC" + action + "调用失败", e);
        }
    }

    /**
     * 拼接 NC 服务根地址，未配置时抛业务异常
     *
     * @return 服务根地址（不含结尾斜杠）
     * @throws BizException base-url 未配置时抛出
     */
    private String joinBase() {
        if (!StringUtils.hasText(ncProperties.getBaseUrl())) {
            throw new BizException(ResultCode.PARAM_INVALID, "用友NC base-url 未配置");
        }
        return ncProperties.getBaseUrl();
    }
}
