package com.cacch.integration.config.hongtu;

import com.cacch.integration.common.config.hongtu.HongtuProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 鸿图（旷视）配置注册
 *
 * @author hongfu_zhou@cacch.com
 */
@Configuration
@EnableConfigurationProperties(HongtuProperties.class)
public class HongtuConfiguration {
}
