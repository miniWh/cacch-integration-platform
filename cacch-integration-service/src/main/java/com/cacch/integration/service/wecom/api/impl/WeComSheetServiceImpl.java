package com.cacch.integration.service.wecom.api.impl;

import com.cacch.integration.common.event.wecom.WeComSheetQueryFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.WeComSheetClient;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataRequest;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.cacch.integration.service.wecom.api.IWeComSheetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * 企业微信在线表格服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeComSheetServiceImpl implements IWeComSheetService {

    private final WeComSheetClient weComSheetClient;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public WeComSheetPropertiesResponse getSheetProperties(String accessToken, String docId) {
        String action = "查询子表行列信息";
        WeComSheetPropertiesRequest request = WeComSheetPropertiesRequest.builder()
                .docid(docId)
                .build();
        try {
            WeComSheetPropertiesResponse response = weComSheetClient.getSheetProperties(accessToken, request);
            assertWeComSuccess(response, action);
            return response;
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    @Override
    public WeComSheetRangeDataResponse getSheetRangeData(String accessToken, String docId, String sheetId, String range) {
        String action = "查询区域数据";
        WeComSheetRangeDataRequest request = WeComSheetRangeDataRequest.builder()
                .docid(docId)
                .sheetId(sheetId)
                .range(range)
                .build();
        try {
            WeComSheetRangeDataResponse response = weComSheetClient.getSheetRangeData(accessToken, request);
            assertWeComSuccess(response, action);
            return response;
        } catch (BizException e) {
            throw handleFailure(docId, action, e);
        }
    }

    /**
     * 记录 ERROR 日志、发布告警事件后原样返回异常供上层重抛
     */
    private BizException handleFailure(String docId, String action, BizException e) {
        log.error("【WeComSheet】{}失败, docId={}, errCode={}, reason={}", action, docId, e.getCode(), e.getMessage(), e);
        applicationEventPublisher.publishEvent(new WeComSheetQueryFailedEvent(docId, action, e.getMessage()));
        return e;
    }

    private void assertWeComSuccess(WeComBaseResponse response, String action) {
        if (!response.isSuccess()) {
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    String.format("企业微信在线表格%s失败, errcode=%d, errmsg=%s", action, response.getErrCode(), response.getErrMsg()));
        }
    }
}
