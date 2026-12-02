package com.cacch.integration.config.nc;

import com.cacch.integration.common.config.nc.NcProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 用友 NC 配置注册
 *
 * @author hongfu_zhou@cacch.com
 */
@Configuration
@EnableConfigurationProperties(NcProperties.class)
public class NcConfiguration {
}
