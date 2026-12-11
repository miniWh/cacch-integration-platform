package com.cacch.integration.service.crm.api;

import com.cacch.integration.integration.crm.client.dto.CrmProductQueryRequest;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryResponse;

import java.util.Collection;
import java.util.Map;

/**
 * 勤策 CRM 商品域服务
 *
 * @author hongfu_zhou@cacch.com
 */
public interface ICrmProductService {

    /**
     * 查询商品
     *
     * <p>查询条件全部可选；请求为空时按空条件查询第一页。</p>
     *
     * @param request 商品查询条件，可为空
     * @return 商品查询响应，response_data 为商品列表
     * @throws com.cacch.integration.common.exception.BizException return_code 非 0 或调用失败时抛出
     */
    CrmProductQueryResponse queryProducts(CrmProductQueryRequest request);

    /**
     * 按产品名称批量获取物料编码
     *
     * <p>拉取 CRM 全部正常商品（结果本地缓存 {@code CrmProductConstants.PRODUCT_CACHE_TTL_MINUTES} 分钟），
     * 产品名称去除首尾空白、转大写后优先与商品简称完全相等匹配，未命中再与商品名称完全相等匹配；
     * 未匹配或同一名称对应多个编码时不返回该名称。</p>
     *
     * @param productNames 产品名称集合，可为空
     * @return 物料编码映射，键为入参产品名称原值，未匹配的名称不在映射中
     * @throws com.cacch.integration.common.exception.BizException 商品查询失败时抛出
     */
    Map<String, String> mapPdCodeByNames(Collection<String> productNames);
}
