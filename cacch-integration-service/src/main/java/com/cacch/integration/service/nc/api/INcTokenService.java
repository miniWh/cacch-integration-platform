package com.cacch.integration.service.nc.api;

/**
 * 用友 NC Token 服务
 *
 * @author hongfu_zhou@cacch.com
 */
public interface INcTokenService {

    /**
     * 按用户编码获取 NC 访问令牌（优先进程内缓存，过期后重新申请）
     *
     * @param usercode 用户编码，不可为空，由调用方动态传入
     * @return 访问令牌
     * @throws com.cacch.integration.common.exception.BizException usercode 为空、NC 返回失败或调用失败时抛出
     */
    String getToken(String usercode);
}
