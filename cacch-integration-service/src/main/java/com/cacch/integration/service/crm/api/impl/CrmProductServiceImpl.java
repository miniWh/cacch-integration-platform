package com.cacch.integration.service.crm.api.impl;

import com.cacch.integration.common.constant.crm.CrmProductConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.crm.client.CrmProductClient;
import com.cacch.integration.integration.crm.client.dto.CrmProductInfo;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryRequest;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryResponse;
import com.cacch.integration.service.crm.api.ICrmProductService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 勤策 CRM 商品域服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrmProductServiceImpl implements ICrmProductService {

    private static final String NORMAL_PRODUCT_CACHE_KEY = "normal";

    /**
     * 全量正常商品缓存：全量拉取代价高，缓存时长内多个 PO 复用同一份商品列表
     */
    private final Cache<String, List<CrmProductInfo>> normalProductCache = Caffeine.newBuilder()
            .maximumSize(1)
            .expireAfterWrite(CrmProductConstants.PRODUCT_CACHE_TTL_MINUTES, TimeUnit.MINUTES)
            .build();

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
        List<CrmProductInfo> products = normalProductCache.get(NORMAL_PRODUCT_CACHE_KEY, key -> listNormalProducts());
        Map<String, Set<String>> codesByShortName = new HashMap<>();
        Map<String, Set<String>> codesByName = new HashMap<>();
        for (CrmProductInfo product : products) {
            String pdCode = StringUtils.hasText(product.getPrdCode()) ? product.getPrdCode().trim() : null;
            if (pdCode == null) {
                continue;
            }
            addPdCode(codesByShortName, product.getPrdShortName(), pdCode);
            addPdCode(codesByName, product.getPrdName(), pdCode);
        }
        Map<String, String> pdCodeByNames = new HashMap<>();
        for (String productName : productNames) {
            String key = normalizeName(productName);
            String pdCode = singlePdCode(codesByShortName.get(key));
            if (pdCode == null) {
                pdCode = singlePdCode(codesByName.get(key));
            }
            if (pdCode != null) {
                pdCodeByNames.put(productName, pdCode);
            }
        }
        return pdCodeByNames;
    }

    /**
     * 分页拉取 CRM 全部正常商品，已删除的商品不参与物料编码匹配
     *
     * @return 正常商品列表
     */
    private List<CrmProductInfo> listNormalProducts() {
        List<CrmProductInfo> products = new ArrayList<>();
        int maxPageNumber = CrmProductConstants.DEFAULT_PAGE_NUMBER + CrmProductConstants.PRODUCT_MAX_PAGES;
        for (int pageNumber = CrmProductConstants.DEFAULT_PAGE_NUMBER; pageNumber < maxPageNumber; pageNumber++) {
            CrmProductQueryRequest query = new CrmProductQueryRequest();
            query.setPageNumber(pageNumber);
            List<CrmProductInfo> pageData = queryProducts(query).getResponseData();
            if (pageData == null) {
                throw new BizException(ResultCode.INTEGRATION_ERROR, "查询商品响应为空");
            }
            if (pageData.isEmpty()) {
                break;
            }
            for (CrmProductInfo product : pageData) {
                if (!CrmProductConstants.STATUS_DELETED.equals(product.getStatus())) {
                    products.add(product);
                }
            }
            if (pageData.size() < CrmProductConstants.DEFAULT_PAGE_SIZE) {
                break;
            }
        }
        log.info("【CrmProduct】全量商品拉取完成, 正常商品数={}", products.size());
        return products;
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
