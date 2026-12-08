package com.cacch.integration.service.wecom.api.impl;

import com.cacch.integration.common.constant.wecom.WeComDocConstants;
import com.cacch.integration.common.event.wecom.WeComSheetCreateFailedEvent;
import com.cacch.integration.common.event.wecom.WeComSmartSheetCreateFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.WeComDocClient;
import com.cacch.integration.integration.wecom.client.dto.doc.WeComCreateDocRequest;
import com.cacch.integration.integration.wecom.client.dto.doc.WeComCreateDocResponse;
import com.cacch.integration.integration.wecom.client.dto.smartsheet.WeComBaseResponse;
import com.cacch.integration.service.wecom.api.IWeComDocService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Function;

/**
 * 企微文档服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeComDocServiceImpl implements IWeComDocService {

    private final WeComDocClient weComDocClient;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public WeComCreateDocResponse createSmartSheetDoc(String accessToken, String docName, List<String> adminUsers) {
        return createDoc(accessToken, WeComDocConstants.DOC_TYPE_SMART_SHEET, "新建智能表格", docName, adminUsers,
                e -> new WeComSmartSheetCreateFailedEvent(docName, e.getMessage()));
    }

    @Override
    public WeComCreateDocResponse createSheetDoc(String accessToken, String docName, List<String> adminUsers) {
        return createDoc(accessToken, WeComDocConstants.DOC_TYPE_SHEET, "新建在线表格", docName, adminUsers,
                e -> new WeComSheetCreateFailedEvent(docName, e.getMessage()));
    }

    private WeComCreateDocResponse createDoc(String accessToken, int docType, String action, String docName,
                                             List<String> adminUsers, Function<BizException, Object> failedEvent) {
        WeComCreateDocRequest request = WeComCreateDocRequest.builder()
                .docType(docType)
                .docName(docName)
                .adminUsers(adminUsers)
                .build();
        try {
            WeComCreateDocResponse response = weComDocClient.createDoc(accessToken, request);
            assertWeComSuccess(response, action);
            return response;
        } catch (BizException e) {
            log.error("【WeComDoc】{}失败, docName={}, errCode={}, reason={}", action, docName, e.getCode(), e.getMessage(), e);
            applicationEventPublisher.publishEvent(failedEvent.apply(e));
            throw e;
        }
    }

    private void assertWeComSuccess(WeComBaseResponse response, String action) {
        if (!response.isSuccess()) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, String.format("企业微信%s失败, errcode=%d, errmsg=%s",
                    action, response.getErrCode(), response.getErrMsg()));
        }
    }
}
