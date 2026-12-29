package com.cacch.integration.service.hongtu.api;

import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonInfo;

/**
 * 鸿图（旷视）人员服务
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHongtuPersonService {

    /**
     * 根据 uuid 查询人员信息
     *
     * @param uuid 员工、访客 uuid，不可为空
     * @return 人员信息；鸿图返回 data 为空时返回 null
     * @throws com.cacch.integration.common.exception.BizException uuid 为空、配置缺失或查询失败时抛出
     */
    HongtuPersonInfo queryPerson(String uuid);
}
