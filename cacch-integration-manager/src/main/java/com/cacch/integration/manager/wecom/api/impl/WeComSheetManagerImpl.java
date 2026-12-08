package com.cacch.integration.manager.wecom.api.impl;

import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import com.cacch.integration.manager.wecom.api.IWeComSheetManager;
import com.cacch.integration.manager.wecom.api.IWeComTokenManager;
import com.cacch.integration.service.wecom.api.IWeComSheetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * 企业微信在线表格编排实现 — 使用自建应用配置获取 access_token 后调用 Service
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComSheetManagerImpl implements IWeComSheetManager {

    private final IWeComSheetService weComSheetService;
    private final IWeComTokenManager weComTokenManager;
    private final WeComProperties weComProperties;

    @Override
    public WeComSheetPropertiesResponse getSheetProperties(String docId) {
        return execute("查询子表行列信息", () -> weComSheetService.getSheetProperties(resolveAccessToken(), docId));
    }

    @Override
    public WeComSheetRangeDataResponse getSheetRangeData(String docId, String sheetId, String range) {
        return execute("查询区域数据", () -> weComSheetService.getSheetRangeData(resolveAccessToken(), docId, sheetId, range));
    }

    private String resolveAccessToken() {
        WeComAppConfig appConfig = weComProperties.findSelfBuiltApp()
                .orElseThrow(() -> new BizException(ResultCode.PARAM_INVALID, "未配置企微自建应用（wecom.apps）"));
        log.debug("【WeComSheet】使用自建应用鉴权, corpid={}, appKey={}", appConfig.getCorpid(), appConfig.getAppKey());
        return weComTokenManager.getAccessToken(appConfig.getCorpid(), appConfig.getAppKey());
    }

    private <T> T execute(String action, SheetCall<T> call) {
        try {
            return call.run();
        } catch (BizException e) {
            log.info("【WeComSheet】编排层{}终止, reason={}", action, e.getMessage());
            log.error("【WeComSheet】编排层{}失败, errCode={}, errMsg={}", action, e.getCode(), e.getMessage());
            throw e;
        } catch (RestClientException e) {
            log.info("【WeComSheet】编排层{}终止, reason={}", action, e.getMessage());
            log.error("【WeComSheet】编排层{} HTTP 异常", action, e);
            throw new BizException(ResultCode.INTEGRATION_TIMEOUT, "企业微信在线表格" + action + "超时", e);
        } catch (Exception e) {
            log.info("【WeComSheet】编排层{}终止, reason={}", action, e.getMessage());
            log.error("【WeComSheet】编排层{}发生未知异常", action, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "企业微信在线表格" + action + "失败", e);
        }
    }

    @FunctionalInterface
    private interface SheetCall<T> {
        T run();
    }
}
