package com.cacch.integration.integration.nc.support;

import com.cacch.integration.common.config.nc.NcProperties;
import com.cacch.integration.common.constant.nc.NcTokenLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.nc.client.NcTokenClient;
import com.cacch.integration.integration.nc.client.dto.NcGetTokenResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 用友 NC Token 获取与进程内缓存
 *
 * <p>按 usercode 分别申请与缓存 Token；NC 未返回有效期，
 * 按 {@code nc.token-cache-minutes} 缓存，过期后重新获取。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NcTokenSupport {

    private static final String BIZ = NcTokenLogConstants.LOG_BIZ;

    private final NcTokenClient ncTokenClient;
    private final NcProperties ncProperties;

    /**
     * 按 usercode 隔离的 Token 缓存
     */
    private final ConcurrentHashMap<String, CachedToken> tokenCache = new ConcurrentHashMap<>();

    /**
     * 按用户编码获取 Token（优先本地缓存，过期后重新申请）
     *
     * @param usercode 用户编码，不可为空
     * @return 访问令牌
     * @throws BizException usercode 为空、NC 返回失败或调用失败时抛出
     */
    public String getToken(String usercode) {
        if (!StringUtils.hasText(usercode)) {
            log.info("【{}】获取 Token 终止, reason=usercode 为空", BIZ);
            throw new BizException(ResultCode.PARAM_INVALID, "用友NC usercode 不能为空");
        }
        String userKey = usercode.trim();

        CachedToken current = tokenCache.get(userKey);
        if (current != null && current.expireAtMillis() > System.currentTimeMillis()) {
            log.info("【{}】Token 本地缓存命中, usercode={}", BIZ, userKey);
            return current.token();
        }

        NcGetTokenResponse response = ncTokenClient.getToken(userKey);
        if (!response.isSuccess()) {
            String msg = "code=" + response.getCode() + ", message=" + response.getMessage()
                    + ", errMsg=" + response.getErrMsg();
            log.info("【{}】获取 Token 终止, reason={}, usercode={}", BIZ, msg, userKey);
            throw new BizException(ResultCode.INTEGRATION_AUTH_FAILED, "用友NC获取 Token 失败: " + msg);
        }
        if (response.getData() == null || !StringUtils.hasText(response.getData().getToken())) {
            log.info("【{}】获取 Token 终止, reason=响应中 token 为空, usercode={}", BIZ, userKey);
            throw new BizException(ResultCode.INTEGRATION_AUTH_FAILED, "用友NC获取 Token 失败: 响应中 token 为空");
        }

        String token = response.getData().getToken();
        long cacheMillis = ncProperties.getTokenCacheMinutes() * 60_000L;
        tokenCache.put(userKey, new CachedToken(token, System.currentTimeMillis() + cacheMillis));
        log.info("【{}】Token 获取成功并缓存, usercode={}, cacheMillis={}", BIZ, userKey, cacheMillis);
        return token;
    }

    /**
     * 缓存令牌
     *
     * @param token          令牌
     * @param expireAtMillis 过期时间戳（毫秒）
     */
    private record CachedToken(String token, long expireAtMillis) {
    }
}
