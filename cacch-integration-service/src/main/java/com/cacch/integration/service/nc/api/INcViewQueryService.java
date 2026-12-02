package com.cacch.integration.service.nc.api;

import com.cacch.integration.integration.nc.client.dto.NcViewQueryData;

/**
 * 用友 NC 视图数据查询服务
 *
 * @author hongfu_zhou@cacch.com
 */
public interface INcViewQueryService {

    /**
     * 查询视图数据（NC 视图查询统一接口）
     *
     * @param usercode 用户编码，不可为空，用于换取 token
     * @param viewname 视图名称，不可为空
     * @param code     客户编码，不可为空，调用前校验
     * @param pageNum  页码，为空时默认 1
     * @param pageSize 每页数量，为空时默认 500
     * @return 视图分页数据
     * @throws com.cacch.integration.common.exception.BizException 参数为空、获取 token 失败或查询失败时抛出
     */
    NcViewQueryData query(String usercode, String viewname, String code, Integer pageNum, Integer pageSize);
}
