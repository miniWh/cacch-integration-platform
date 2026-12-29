package com.cacch.integration.service.hongtu.api.impl;

import com.cacch.integration.common.constant.hongtu.HongtuPersonLogConstants;
import com.cacch.integration.common.event.hongtu.HongtuPersonQueryFailedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.hongtu.client.HongtuPersonClient;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonInfo;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonQueryRequest;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonQueryResponse;
import com.cacch.integration.service.hongtu.api.IHongtuPersonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 鸿图（旷视）人员服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HongtuPersonServiceImpl implements IHongtuPersonService {

    private static final String BIZ = HongtuPersonLogConstants.LOG_BIZ;

    private final HongtuPersonClient hongtuPersonClient;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public HongtuPersonInfo queryPerson(String uuid) {
        if (!StringUtils.hasText(uuid)) {
            throw new BizException(ResultCode.PARAM_INVALID, "uuid 不能为空");
        }
        String trimmedUuid = uuid.trim();
        try {
            HongtuPersonQueryRequest request = new HongtuPersonQueryRequest();
            request.setUuid(trimmedUuid);

            HongtuPersonQueryResponse response = hongtuPersonClient.queryPerson(request);
            if (response == null || !response.isSuccess()) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, "鸿图人员查询失败：" + resolveFailReason(response));
            }
            HongtuPersonInfo personInfo = response.getData();
            log.info("【{}】{}成功, uuid={}, name={}, type={}", BIZ, HongtuPersonLogConstants.ACTION_PERSON_QUERY,
                    trimmedUuid, personInfo == null ? null : personInfo.getName(), personInfo == null ? null : personInfo.getType());
            return personInfo;
        } catch (BizException e) {
            log.error("【{}】{}终止, uuid={}, reason={}", BIZ, HongtuPersonLogConstants.ACTION_PERSON_QUERY, trimmedUuid, e.getMessage());
            applicationEventPublisher.publishEvent(new HongtuPersonQueryFailedEvent(trimmedUuid, e.getMessage()));
            throw e;
        }
    }

    /**
     * 解析失败原因：优先鸿图 msg，其次返回码
     *
     * @param response 查询响应，可为空
     * @return 失败原因描述
     */
    private String resolveFailReason(HongtuPersonQueryResponse response) {
        if (response == null) {
            return "响应为空";
        }
        if (StringUtils.hasText(response.getMsg())) {
            return "code=" + response.getCode() + ", msg=" + response.getMsg();
        }
        return "code=" + response.getCode();
    }
}
