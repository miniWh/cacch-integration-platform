package com.cacch.integration.common.config.hongtu;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * 鸿图（旷视）OpenAPI 配置属性（构造器绑定）
 *
 * <p>配置 POJO 定义在 common 模块，由 web 模块通过 {@code @EnableConfigurationProperties} 注册为 Bean。</p>
 * <p>鸿图为接口签名鉴权：{@code csign = MD5(uri-method-queryParamStr-requestBodyMD5-secret-ctimestamp-cnonce-cappkey)}，
 * 其中 cappkey 为签名公钥，appSecret 为签名私钥；签名私钥禁止写入日志。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
@ConfigurationProperties(prefix = "hongtu")
public class HongtuProperties {

    /**
     * 鸿图服务根地址（不含结尾斜杠）
     */
    private final String baseUrl;

    /**
     * 签名公钥（cappkey）
     */
    private final String cappkey;

    /**
     * 签名私钥（secret），禁止写入日志
     */
    private final String appSecret;

    /**
     * 构造器绑定
     *
     * @param baseUrl   鸿图服务根地址，可空（为空时调用方抛参数异常）
     * @param cappkey   签名公钥，可空（为空时调用方抛参数异常）
     * @param appSecret 签名私钥，可空（为空时调用方抛参数异常），禁止写入日志
     */
    public HongtuProperties(String baseUrl, String cappkey, String appSecret) {
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.cappkey = cappkey;
        this.appSecret = appSecret;
    }

    private static String trimTrailingSlash(String url) {
        if (!StringUtils.hasText(url)) {
            return url;
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
