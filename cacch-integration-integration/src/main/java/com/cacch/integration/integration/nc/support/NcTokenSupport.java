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

import java.util.concurrent.atomic.AtomicReference;

/**
 * 用友 NC Token 获取与进程内缓存
 *
 * <p>NC 未返回 token 有效期，按 {@code nc.token-cache-minutes} 缓存，过期后重新获取。</p>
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

    private final AtomicReference<CachedToken> cachedToken = new AtomicReference<>();

    /**
     * 获取 Token（优先本地缓存，过期后重新申请）
     *
     * @return 访问令牌
     * @throws BizException usercode 未配置、NC 返回失败或调用失败时抛出
     */
    public String getToken() {
        CachedToken current = cachedToken.get();
        if (current != null && current.expireAtMillis() > System.currentTimeMillis()) {
            log.info("【{}】Token 本地缓存命中, usercode={}", BIZ, ncProperties.getUsercode());
            return current.token();
        }

        if (!StringUtils.hasText(ncProperties.getUsercode())) {
            log.info("【{}】获取 Token 终止, reason=usercode 未配置", BIZ);
            throw new BizException(ResultCode.PARAM_INVALID, "用友NC usercode 未配置");
        }
        String usercode = ncProperties.getUsercode().trim();

        NcGetTokenResponse response = ncTokenClient.getToken(usercode);
        if (!response.isSuccess()) {
            String msg = "code=" + response.getCode() + ", message=" + response.getMessage()
                    + ", errMsg=" + response.getErrMsg();
            log.info("【{}】获取 Token 终止, reason={}, usercode={}", BIZ, msg, usercode);
            throw new BizException(ResultCode.INTEGRATION_AUTH_FAILED, "用友NC获取 Token 失败: " + msg);
        }
        if (response.getData() == null || !StringUtils.hasText(response.getData().getToken())) {
            log.info("【{}】获取 Token 终止, reason=响应中 token 为空, usercode={}", BIZ, usercode);
            throw new BizException(ResultCode.INTEGRATION_AUTH_FAILED, "用友NC获取 Token 失败: 响应中 token 为空");
        }

        String token = response.getData().getToken();
        long cacheMillis = ncProperties.getTokenCacheMinutes() * 60_000L;
        cachedToken.set(new CachedToken(token, System.currentTimeMillis() + cacheMillis));
        log.info("【{}】Token 获取成功并缓存, usercode={}, cacheMillis={}", BIZ, usercode, cacheMillis);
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
