package com.cacch.integration.service.crm.api.impl;

import com.cacch.integration.common.constant.crm.CrmProductConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.crm.client.CrmProductClient;
import com.cacch.integration.integration.crm.client.dto.CrmProductInfo;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryRequest;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryResponse;
import com.cacch.integration.service.crm.api.ICrmProductService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 勤策 CRM 商品域服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrmProductServiceImpl implements ICrmProductService {

    private final CrmProductClient crmProductClient;

    @Override
    public CrmProductQueryResponse queryProducts(CrmProductQueryRequest request) {
        CrmProductQueryRequest query = request != null ? request : new CrmProductQueryRequest();
        if (query.getPageNumber() == null || query.getPageNumber() < 1) {
            query.setPageNumber(CrmProductConstants.DEFAULT_PAGE_NUMBER);
        }
        try {
            CrmProductQueryResponse response = crmProductClient.queryProducts(query);
            if (!response.isSuccess()) {
                throw new BizException(ResultCode.INTEGRATION_ERROR,
                        "查询商品失败, return_code=" + response.getReturnCode()
                                + ", return_msg=" + response.getReturnMsg());
            }
            return response;
        } catch (BizException e) {
            log.error("【CrmProduct】查询商品终止, reason={}", e.getMessage());
            throw e;
        } catch (RestClientException e) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, "查询商品调用失败: " + e.getMessage(), e);
        }
    }

    @Override
    public Map<String, String> mapPdCodeByNames(Collection<String> productNames) {
        if (CollectionUtils.isEmpty(productNames)) {
            return Collections.emptyMap();
        }
        Map<String, String> pdCodeByNames = new HashMap<>();
        for (String productName : productNames) {
            String key = normalizeName(productName);
            if (key.isEmpty()) {
                continue;
            }
            String pdCode = queryPdCodeByName(productName.trim(), key);
            if (pdCode == null) {
                log.info("【CrmProduct】商品名称未匹配到物料编码, productName={}", productName);
                continue;
            }
            pdCodeByNames.put(productName, pdCode);
        }
        return pdCodeByNames;
    }

    /**
     * 按商品名称实时查询 CRM，取该名称对应的唯一物料编码
     *
     * <p>先与商品简称完全相等匹配，未命中再与商品名称完全相等匹配；
     * 已删除商品不参与匹配，对应多个编码时视为未匹配。</p>
     *
     * @param prdName        产品名称，作为 prd_name 查询条件
     * @param normalizedName 标准化后的产品名称，用于结果精确匹配
     * @return 唯一物料编码，未匹配或对应多个编码时返回 null
     */
    private String queryPdCodeByName(String prdName, String normalizedName) {
        CrmProductQueryRequest query = new CrmProductQueryRequest();
        query.setPrdName(prdName);
        List<CrmProductInfo> products = queryProducts(query).getResponseData();
        if (products == null) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, "查询商品响应为空");
        }
        Map<String, Set<String>> codesByShortName = new HashMap<>();
        Map<String, Set<String>> codesByName = new HashMap<>();
        for (CrmProductInfo product : products) {
            if (CrmProductConstants.STATUS_DELETED.equals(product.getStatus())) {
                continue;
            }
            String pdCode = StringUtils.hasText(product.getPrdCode()) ? product.getPrdCode().trim() : null;
            if (pdCode == null) {
                continue;
            }
            addPdCode(codesByShortName, product.getPrdShortName(), pdCode);
            addPdCode(codesByName, product.getPrdName(), pdCode);
        }
        String pdCode = singlePdCode(codesByShortName.get(normalizedName));
        return pdCode != null ? pdCode : singlePdCode(codesByName.get(normalizedName));
    }

    private void addPdCode(Map<String, Set<String>> pdCodesByName, String name, String pdCode) {
        String key = normalizeName(name);
        if (!key.isEmpty()) {
            pdCodesByName.computeIfAbsent(key, k -> new HashSet<>()).add(pdCode);
        }
    }

    // 取名称对应的唯一物料编码，未匹配或对应多个编码时返回 null
    private String singlePdCode(Set<String> pdCodes) {
        return pdCodes != null && pdCodes.size() == 1 ? pdCodes.iterator().next() : null;
    }

    private String normalizeName(String name) {
        return name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
    }
}
