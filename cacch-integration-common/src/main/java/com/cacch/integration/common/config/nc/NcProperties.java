package com.cacch.integration.common.config.nc;

import com.cacch.integration.common.constant.nc.NcConstants;
import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * 用友 NC 配置属性（构造器绑定）
 *
 * <p>配置 POJO 定义在 common 模块，由 web 模块通过 {@code @EnableConfigurationProperties} 注册为 Bean。</p>
 * <p>usercode 由调用方按业务动态传入，不在配置中固定。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
@ConfigurationProperties(prefix = "nc")
public class NcProperties {

    /**
     * NC 服务根地址（不含结尾斜杠）
     */
    private final String baseUrl;

    /**
     * Token 进程内缓存分钟数
     */
    private final int tokenCacheMinutes;

    /**
     * 构造器绑定
     *
     * @param baseUrl           NC 服务根地址
     * @param tokenCacheMinutes Token 缓存分钟数，为空时取默认值
     */
    public NcProperties(String baseUrl, Integer tokenCacheMinutes) {
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.tokenCacheMinutes = tokenCacheMinutes != null && tokenCacheMinutes > 0
                ? tokenCacheMinutes : NcConstants.DEFAULT_TOKEN_CACHE_MINUTES;
    }

    private static String trimTrailingSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return url;
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
