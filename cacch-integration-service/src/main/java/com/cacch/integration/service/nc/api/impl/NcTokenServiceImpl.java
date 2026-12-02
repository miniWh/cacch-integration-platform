package com.cacch.integration.service.nc.api.impl;

import com.cacch.integration.common.config.nc.NcProperties;
import com.cacch.integration.common.event.nc.NcTokenFetchFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.integration.nc.support.NcTokenSupport;
import com.cacch.integration.service.nc.api.INcTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * 用友 NC Token 服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NcTokenServiceImpl implements INcTokenService {

    private final NcTokenSupport ncTokenSupport;

    private final NcProperties ncProperties;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public String getToken() {
        try {
            return ncTokenSupport.getToken();
        } catch (BizException e) {
            log.error("【NcToken】获取 Token 终止, reason={}", e.getMessage());
            applicationEventPublisher.publishEvent(new NcTokenFetchFailedEvent(ncProperties.getUsercode(), e.getMessage()));
            throw e;
        }
    }
}
