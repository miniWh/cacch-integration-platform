package com.cacch.integration.integration.hongtu.client;

import com.cacch.integration.common.config.hongtu.HongtuProperties;
import com.cacch.integration.common.constant.hongtu.HongtuPersonConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.hongtu.client.dto.HongtuBaseResponse;
import com.cacch.integration.integration.support.RestTemplateHttpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 鸿图（旷视）客户端抽象基类
 *
 * <p>统一承载：请求体序列化（签名与出站报文使用同一份字符串）、接口签名计算、
 * URL 拼接、通用响应空判断与异常兜底；出入参日志由 {@link RestTemplateHttpClient} 统一脱敏打印。</p>
 *
 * <p>签名规则：{@code csign = MD5(uri-method-queryParamStr-requestBodyMD5-secret-ctimestamp-cnonce-cappkey)}，
 * 结果为 32 位小写。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractHongtuClient {

    protected static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder().build();

    protected final RestTemplateHttpClient httpClient;
    protected final HongtuProperties hongtuProperties;

    /**
     * 发送带签名的 JSON POST 请求并解析为指定响应类型
     *
     * @param biz          日志业务标识，如 HongtuPersonLogConstants.LOG_BIZ
     * @param action       操作标识（日志用）
     * @param path         接口路径（以 / 开头，同时作为签名 uri）
     * @param body         请求体对象，为空时按 "{}" 参与签名
     * @param responseType 响应类型 Class
     * @param bizKey       日志用业务键（如 uuid=xxx）
     * @param <T>          响应类型，须继承 {@link HongtuBaseResponse}
     * @return 解析后的响应体
     * @throws BizException base-url / cappkey / appSecret 未配置、序列化失败、调用超时或网络异常时抛出
     */
    protected <T extends HongtuBaseResponse<?>> T post(String biz, String action, String path, Object body,
                                                       Class<T> responseType, String bizKey) {
        String url = joinBase() + path;
        try {
            String bodyJson = body == null ? HongtuPersonConstants.EMPTY_BODY_JSON : OBJECT_MAPPER.writeValueAsString(body);
            HttpHeaders headers = buildSignHeaders(path, bodyJson);
            return httpClient.doPostOrPut(HttpMethod.POST, url, bodyJson, headers, biz, action, responseType);
        } catch (BizException e) {
            throw e;
        } catch (RestClientException e) {
            log.info("【{}】{}终止, {}, reason={}", biz, action, bizKey, e.getMessage());
            log.error("【{}】{} HTTP 调用失败, {}", biz, action, bizKey, e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "鸿图" + action + "超时或网络异常", e);
        } catch (Exception e) {
            log.info("【{}】{}终止, {}, reason={}", biz, action, bizKey, e.getMessage());
            log.error("【{}】{} 处理失败, {}", biz, action, bizKey, e);
            throw new BizException(ResultCode.INTEGRATION_ERROR, "鸿图" + action + "调用失败", e);
        }
    }

    /**
     * 构造签名请求头（ctimestamp / cnonce / cappkey / csign）
     *
     * @param path     接口路径，参与签名
     * @param bodyJson 实际发出的 JSON 报文，其 MD5 参与签名
     * @return 含签名头的 HTTP Headers
     * @throws BizException cappkey 或 appSecret 未配置时抛出
     */
    private HttpHeaders buildSignHeaders(String path, String bodyJson) {
        String cappkey = hongtuProperties.getCappkey();
        if (!StringUtils.hasText(cappkey)) {
            throw new BizException(ResultCode.PARAM_INVALID, "鸿图 cappkey 未配置");
        }
        String secretKey = hongtuProperties.getAppSecret();
        if (!StringUtils.hasText(secretKey)) {
            throw new BizException(ResultCode.PARAM_INVALID, "鸿图 appSecret 未配置");
        }

        String timestamp = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String requestBodyMd5 = DigestUtils.md5DigestAsHex(bodyJson.getBytes(StandardCharsets.UTF_8));
        String signSource = String.join(HongtuPersonConstants.SIGN_SEPARATOR, path, HongtuPersonConstants.HTTP_METHOD_POST,
                HongtuPersonConstants.EMPTY_QUERY_PARAM, requestBodyMd5, secretKey, timestamp, nonce, cappkey);
        String sign = DigestUtils.md5DigestAsHex(signSource.getBytes(StandardCharsets.UTF_8));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HongtuPersonConstants.HEADER_TIMESTAMP, timestamp);
        headers.set(HongtuPersonConstants.HEADER_NONCE, nonce);
        headers.set(HongtuPersonConstants.HEADER_APP_KEY, cappkey);
        headers.set(HongtuPersonConstants.HEADER_SIGN, sign);
        return headers;
    }

    /**
     * 拼接鸿图服务根地址，未配置时抛业务异常
     *
     * @return 服务根地址（不含结尾斜杠）
     * @throws BizException base-url 未配置时抛出
     */
    private String joinBase() {
        if (!StringUtils.hasText(hongtuProperties.getBaseUrl())) {
            throw new BizException(ResultCode.PARAM_INVALID, "鸿图 base-url 未配置");
        }
        return hongtuProperties.getBaseUrl();
    }
}
