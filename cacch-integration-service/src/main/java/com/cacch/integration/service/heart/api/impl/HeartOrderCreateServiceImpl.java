package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.config.heart.HeartProperties.FeeSplitQuote;
import com.cacch.integration.common.constant.crm.CrmProductConstants;
import com.cacch.integration.common.constant.heart.HeartBomConstants;
import com.cacch.integration.common.constant.heart.HeartContractConstants;
import com.cacch.integration.common.constant.heart.HeartOrderConstants;
import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.dto.heart.HeartOrderCreateResult;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartOrderSubmitDO;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.entity.heart.HeartPoItemDO;
import com.cacch.integration.integration.crm.client.CrmProductClient;
import com.cacch.integration.integration.crm.client.dto.CrmContractAddRequest;
import com.cacch.integration.integration.crm.client.dto.CrmContractAddResponse;
import com.cacch.integration.integration.crm.client.dto.CrmContractDetailItem;
import com.cacch.integration.integration.crm.client.dto.CrmProductInfo;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryRequest;
import com.cacch.integration.integration.crm.client.dto.CrmProductQueryResponse;
import com.cacch.integration.mapper.heart.HeartOrderSubmitMapper;
import com.cacch.integration.mapper.heart.HeartPoItemMapper;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.service.crm.api.ICrmContractService;
import com.cacch.integration.service.heart.api.IHeartOrderCreateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Heart 客户 PO 建单服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartOrderCreateServiceImpl implements IHeartOrderCreateService {

    private static final String LOG_BIZ = HeartOrderLogConstants.LOG_BIZ;

    private static final int FAIL_REASON_MAX_LENGTH = 1000;

    private static final int REMARK_MAX_LENGTH = 1000;

    /**
     * 附件字段序列化用，与 Mdm*IngestServiceImpl 保持同一写法
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final HeartPoMapper heartPoMapper;

    private final HeartPoItemMapper heartPoItemMapper;

    private final HeartOrderSubmitMapper heartOrderSubmitMapper;

    private final ICrmContractService crmContractService;

    private final CrmProductClient crmProductClient;

    private final HeartProperties heartProperties;

    private final PlatformTransactionManager transactionManager;

    /**
     * 建单流程（不开启长事务）
     *
     * <p>CRM 建单为外部 HTTP 调用，无法随本地事务回滚，因此整体流程不加事务，
     * 改为「条件更新认领 → 预写 PROCESSING 记录 → 调用 CRM → 本地短事务收尾」：</p>
     * <ol>
     *   <li>认领：{@code CREDIT_RESOLVED → CREATING} 条件更新，成功者才允许调用 CRM，杜绝并发重复建单；</li>
     *   <li>预写提交记录（PROCESSING），保证调用前有留痕，异常中断可追溯；</li>
     *   <li>CRM 返回后在本地短事务内同时完成「提交记录终态 + PO 状态推进」，避免半更新。</li>
     * </ol>
     */
    @Override
    public HeartOrderCreateResult createOrder(Long poId) {
        if (poId == null) {
            log.info("【{}】建单终止：poId 为空", LOG_BIZ);
            throw new BizException(ResultCode.PARAM_MISSING, "poId 不能为空");
        }
        HeartPoDO po = heartPoMapper.selectById(poId);
        if (po == null) {
            log.info("【{}】建单终止：PO 不存在, poId={}", LOG_BIZ, poId);
            throw new BizException(ResultCode.PARAM_INVALID, "PO 不存在, poId=" + poId);
        }
        HeartOrderSubmitDO successRecord = findSuccessRecord(poId);
        if (successRecord != null) {
            log.info("【{}】建单终止：已存在成功提交记录，幂等跳过, poId={}, poNo={}, crmContractNo={}",
                    LOG_BIZ, poId, po.getPoNo(), successRecord.getCrmContractNo());
            return HeartOrderCreateResult.skipped(successRecord.getCrmContractId(), successRecord.getCrmContractNo());
        }
        if (!isClaimable(po)) {
            if (HeartPoProcessStatusConstants.CREATING.equals(po.getProcessStatus())) {
                log.info("【{}】建单终止：PO 正在由其他请求处理, poId={}, poNo={}, lastSubmitAt={}",
                        LOG_BIZ, poId, po.getPoNo(), po.getLastSubmitAt());
                return new HeartOrderCreateResult(true, true, "PO 正在由其他请求处理，跳过", null, null);
            }
            log.info("【{}】建单终止：状态不可建单, poId={}, poNo={}, processStatus={}",
                    LOG_BIZ, poId, po.getPoNo(), po.getProcessStatus());
            throw new BizException(ResultCode.PARAM_INVALID,
                    "PO 状态不可建单, processStatus=" + po.getProcessStatus());
        }
        // 认领：条件更新保证同一 PO 同一时刻只有一个处理者（并发重复建单的唯一防线）
        if (!claim(po)) {
            log.info("【{}】建单终止：PO 已被并发认领或状态已推进, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo());
            return new HeartOrderCreateResult(true, true, "PO 已被并发认领，跳过", null, null);
        }

        String traceId = currentTraceId();
        long start = System.currentTimeMillis();
        CrmContractAddRequest request = null;
        try {
            List<HeartPoItemDO> items = listItems(poId);
            if (CollectionUtils.isEmpty(items)) {
                throw new BizException(ResultCode.PARAM_MISSING, "PO 明细为空, poNo=" + po.getPoNo());
            }
            fillProductIds(po, items);
            FeeSplit feeSplit = resolveFeeSplit(po, items);
            request = buildRequest(po, items, feeSplit);
            savePayloadSnapshot(poId, request);
            saveFeeSplit(poId, feeSplit);
        } catch (BizException e) {
            log.error("【{}】建单前置校验失败, poId={}, poNo={}, error={}", LOG_BIZ, poId, po.getPoNo(), e.getMessage());
            return fail(po, request, null, e.getMessage(), System.currentTimeMillis() - start, traceId);
        } catch (Exception e) {
            log.error("【{}】建单报文组装异常, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo(), e);
            return fail(po, request, null, "建单报文组装异常: " + e.getMessage(),
                    System.currentTimeMillis() - start, traceId);
        }

        // 调用 CRM 前预写 PROCESSING 记录：即使后续进程中断，也留有「已发起建单」痕迹
        Long submitRecordId;
        try {
            submitRecordId = insertSubmitRecord(po, request, HeartOrderConstants.RECORD_STATUS_PROCESSING,
                    null, null, traceId);
        } catch (Exception e) {
            log.error("【{}】提交记录预写失败, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo(), e);
            releaseClaim(poId, po.getPoNo(), "提交记录预写失败: " + e.getMessage());
            return HeartOrderCreateResult.failed("提交记录预写失败: " + e.getMessage());
        }

        CrmContractAddResponse response;
        try {
            response = crmContractService.addContract(request);
        } catch (BizException e) {
            log.error("【{}】CRM 建单失败, poId={}, poNo={}, error={}", LOG_BIZ, poId, po.getPoNo(), e.getMessage());
            return fail(po, request, submitRecordId, e.getMessage(), System.currentTimeMillis() - start, traceId);
        } catch (Exception e) {
            log.error("【{}】CRM 建单异常, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo(), e);
            return fail(po, request, submitRecordId, "CRM 建单异常: " + e.getMessage(),
                    System.currentTimeMillis() - start, traceId);
        }

        long durationMs = System.currentTimeMillis() - start;
        JsonNode responseData = unwrapData(response.getResponseData());
        String crmContractId = textValue(responseData, "id", "contractId");
        String crmContractNo = textValue(responseData, "contractNo", "contract_no", "code", "number");
        if (!StringUtils.hasText(crmContractNo)) {
            log.info("【{}】CRM 建单成功但未解析到合同编号, poId={}, poNo={}, crmContractId={}",
                    LOG_BIZ, poId, po.getPoNo(), crmContractId);
        }

        // 本地收尾：记录终态与状态推进在同一短事务内完成，任一失败整体回滚
        try {
            localTransaction().executeWithoutResult(status -> {
                updateSubmitRecord(submitRecordId, HeartOrderConstants.RECORD_STATUS_SUCCESS, response,
                        buildResponsePayload(response, responseData), crmContractId, crmContractNo, null, durationMs);
                markOrderCreated(poId);
            });
        } catch (Exception e) {
            // CRM 已建单成功，本地无法留痕时必须阻止自动重试，否则会重复建单
            log.error("【{}】CRM 建单成功但本地落库失败，转人工核对, poId={}, poNo={}, crmContractId={}, crmContractNo={}",
                    LOG_BIZ, poId, po.getPoNo(), crmContractId, crmContractNo, e);
            markManualReview(poId, "CRM 建单成功但本地落库失败, crmContractNo=" + crmContractNo);
            return HeartOrderCreateResult.created(crmContractId, crmContractNo);
        }
        log.info("【{}】建单成功, poId={}, poNo={}, crmContractId={}, crmContractNo={}, durationMs={}",
                LOG_BIZ, poId, po.getPoNo(), crmContractId, crmContractNo, durationMs);
        return HeartOrderCreateResult.created(crmContractId, crmContractNo);
    }

    /**
     * 按物料编码补全 CRM 产品对象 ID
     *
     * <p>已有产品对象 ID 的明细跳过，同一物料编码在本次提交内只查询一次；
     * 查询失败、未命中或物料编码为空时抛出 {@link BizException}，由建单流程写入失败原因并阻断提交。</p>
     *
     * @param po    PO 主表
     * @param items 明细行
     */
    private void fillProductIds(HeartPoDO po, List<HeartPoItemDO> items) {
        Map<String, String> resolved = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        for (HeartPoItemDO item : items) {
            if (StringUtils.hasText(item.getProductId())) {
                log.info("【{}】跳过产品对象ID查询：明细已有产品ID, poNo={}, lineNo={}, pdCode={}, productId={}",
                        LOG_BIZ, po.getPoNo(), item.getLineNo(), item.getPdCode(), item.getProductId());
                continue;
            }
            String pdCode = item.getPdCode() == null ? "" : item.getPdCode().trim();
            if (pdCode.isEmpty()) {
                missing.add("lineNo=" + item.getLineNo());
                continue;
            }
            if (!resolved.containsKey(pdCode)) {
                resolved.put(pdCode, queryProductId(po, pdCode));
            }
            String productId = resolved.get(pdCode);
            if (!StringUtils.hasText(productId)) {
                if (!missing.contains(pdCode)) {
                    missing.add(pdCode);
                }
                continue;
            }
            item.setProductId(productId);
            heartPoItemMapper.updateById(item);
            log.info("【{}】回写产品对象ID, poNo={}, lineNo={}, pdCode={}, productId={}",
                    LOG_BIZ, po.getPoNo(), item.getLineNo(), pdCode, productId);
        }
        if (!missing.isEmpty()) {
            throw new BizException(ResultCode.PARAM_MISSING,
                    "CRM产品对象ID缺失, poNo=" + po.getPoNo() + ", pdCode=" + String.join(";", missing));
        }
    }

    /**
     * 按物料编码查询 CRM 产品对象 ID（prd_waiqin365_id）
     *
     * @param po     PO 主表
     * @param pdCode 物料编码
     * @return 产品对象 ID；未命中或商品已删除时返回 {@code null}
     */
    private String queryProductId(HeartPoDO po, String pdCode) {
        CrmProductQueryRequest query = new CrmProductQueryRequest();
        query.setPageNumber(CrmProductConstants.DEFAULT_PAGE_NUMBER);
        query.setPrdCode(pdCode);
        CrmProductQueryResponse response;
        try {
            response = crmProductClient.queryProducts(query);
        } catch (Exception e) {
            log.error("【{}】CRM商品查询异常, poNo={}, pdCode={}", LOG_BIZ, po.getPoNo(), pdCode, e);
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "CRM商品查询异常, poNo=" + po.getPoNo() + ", pdCode=" + pdCode + ", error=" + e.getMessage(), e);
        }
        if (!response.isSuccess()) {
            log.error("【{}】CRM商品查询失败, poNo={}, pdCode={}, returnCode={}, returnMsg={}",
                    LOG_BIZ, po.getPoNo(), pdCode, response.getReturnCode(), response.getReturnMsg());
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "CRM商品查询失败, poNo=" + po.getPoNo() + ", pdCode=" + pdCode
                            + ", return_code=" + response.getReturnCode() + ", return_msg=" + response.getReturnMsg());
        }
        List<CrmProductInfo> products = response.getResponseData();
        if (CollectionUtils.isEmpty(products)) {
            return null;
        }
        return products.stream()
                .filter(product -> pdCode.equals(product.getPrdCode() == null ? null : product.getPrdCode().trim()))
                .filter(product -> !CrmProductConstants.STATUS_DELETED.equals(product.getStatus()))
                .map(CrmProductInfo::getPrdWaiqin365Id)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(null);
    }

    /**
     * 判断 PO 是否可认领建单
     *
     * <p>信用余额已回写状态直接可认领；{@code CREATING} 仅当认领时间已超时才允许重新认领
     * （进程异常中断的兜底）。</p>
     *
     * @param po PO 主表
     * @return 是否可认领
     */
    private boolean isClaimable(HeartPoDO po) {
        if (HeartPoProcessStatusConstants.CREDIT_RESOLVED.equals(po.getProcessStatus())
                || HeartPoProcessStatusConstants.PORT_RESOLVED.equals(po.getProcessStatus())) {
            return true;
        }
        return HeartPoProcessStatusConstants.CREATING.equals(po.getProcessStatus()) && isClaimExpired(po);
    }

    /**
     * 判断建单认领是否已超时
     *
     * @param po PO 主表
     * @return 是否超时
     */
    private boolean isClaimExpired(HeartPoDO po) {
        return po.getLastSubmitAt() == null || po.getLastSubmitAt().isBefore(LocalDateTime.now()
                .minusMinutes(HeartOrderConstants.CREATE_CLAIM_TIMEOUT_MINUTES));
    }

    /**
     * 认领 PO：状态置为 CREATING，并原子累加提交次数
     *
     * @param po PO 主表（使用读取时的状态做 CAS）
     * @return 是否认领成功
     */
    private boolean claim(HeartPoDO po) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, po.getId())
                .eq(HeartPoDO::getProcessStatus, po.getProcessStatus())
                .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREATING)
                .set(HeartPoDO::getLastSubmitAt, LocalDateTime.now())
                .setSql("submit_count = submit_count + 1"));
        return rows > 0;
    }

    /**
     * 本地短事务模板（仅包裹本地库操作，不含 CRM 调用）
     *
     * @return 事务模板
     */
    private TransactionTemplate localTransaction() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setTimeout(10);
        return template;
    }

    /**
     * 查询已成功的提交记录
     *
     * @param poId PO 主键
     * @return 成功记录，不存在返回 null
     */
    private HeartOrderSubmitDO findSuccessRecord(Long poId) {
        return heartOrderSubmitMapper.selectOne(Wrappers.<HeartOrderSubmitDO>lambdaQuery()
                .eq(HeartOrderSubmitDO::getPoId, poId)
                .eq(HeartOrderSubmitDO::getSubmitStatus, HeartOrderConstants.RECORD_STATUS_SUCCESS)
                .orderByDesc(HeartOrderSubmitDO::getSubmittedAt)
                .last("LIMIT 1"));
    }

    /**
     * 查询 PO 明细行
     *
     * @param poId PO 主键
     * @return 明细行列表
     */
    private List<HeartPoItemDO> listItems(Long poId) {
        return heartPoItemMapper.selectList(Wrappers.<HeartPoItemDO>lambdaQuery()
                .eq(HeartPoItemDO::getPoId, poId)
                .orderByAsc(HeartPoItemDO::getLineNo));
    }

    /**
     * 解析包干费拆分金额
     *
     * <p>报关票数按 PO 内不同产品名称数量判定：1 种产品取 1 票，大于等于 2 种取 2 票。
     * 未命中拆分报价表时阻断建单转人工，避免向 CRM 提交错误费用。</p>
     *
     * @param po    PO 主表
     * @param items 明细行
     * @return 包干费拆分结果，AIT 与 JYX 金额之和等于包干费总额
     * @throws BizException 拆分规则未命中时抛出
     */
    private FeeSplit resolveFeeSplit(HeartPoDO po, List<HeartPoItemDO> items) {
        long productKinds = items.stream()
                .map(HeartPoItemDO::getProductName)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .count();
        int declarations = productKinds >= 2 ? 2 : 1;
        String port = trimToEmpty(po.getPortOfLoading());
        String container = trimToEmpty(po.getContainerType());
        FeeSplitQuote quote = heartProperties.getRule().getFeeSplitQuotes().stream()
                .filter(item -> item.getDeclarations() != null && item.getDeclarations() == declarations)
                .filter(item -> HeartOrderConstants.isSamePort(port, item.getPort()))
                .filter(item -> container.equalsIgnoreCase(trimToEmpty(item.getContainer())))
                .findFirst()
                .orElseThrow(() -> new BizException(ResultCode.PARAM_MISSING,
                        "包干费拆分规则未命中，需人工处理, port=" + port + ", container=" + container
                                + ", 产品种类=" + productKinds + ", 报关票数=" + declarations));
        BigDecimal packageTotal = items.stream()
                .map(item -> zeroIfNull(item.getPackageFee()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal splitTotal = zeroIfNull(quote.getAit()).add(zeroIfNull(quote.getJyx()));
        if (packageTotal.compareTo(splitTotal) != 0) {
            log.warn("【{}】包干费拆分金额与表格包干费不一致, poNo={}, packageFee={}, ait={}, jyx={}, splitTotal={}",
                    LOG_BIZ, po.getPoNo(), packageTotal, quote.getAit(), quote.getJyx(), splitTotal);
        }
        return new FeeSplit(zeroIfNull(quote.getAit()), zeroIfNull(quote.getJyx()));
    }

    /**
     * 组装 contractAdd 请求
     *
     * @param po       PO 主表
     * @param items    明细行
     * @param feeSplit 包干费拆分结果
     * @return 建单请求
     */
    private CrmContractAddRequest buildRequest(HeartPoDO po, List<HeartPoItemDO> items, FeeSplit feeSplit) {
        if (!StringUtils.hasText(po.getCrmPoNo())) {
            throw new BizException(ResultCode.PARAM_MISSING, "CRM PO 号为空, poNo=" + po.getPoNo());
        }
        if (!StringUtils.hasText(po.getPortOfLoadingId())) {
            throw new BizException(ResultCode.PARAM_MISSING, "启运港对象 ID 为空, poNo=" + po.getPoNo());
        }
        if (!StringUtils.hasText(po.getPortOfDischargeId())) {
            throw new BizException(ResultCode.PARAM_MISSING, "目的港对象 ID 为空, poNo=" + po.getPoNo());
        }
        if (!StringUtils.hasText(po.getDestinationId())) {
            throw new BizException(ResultCode.PARAM_MISSING, "目的地对象 ID 为空, poNo=" + po.getPoNo());
        }
        if (!StringUtils.hasText(po.getAttachmentUrl())) {
            throw new BizException(ResultCode.PARAM_MISSING, "PO 附件 URL 为空, poNo=" + po.getPoNo());
        }
        // ETD 为出运计划必填值，缺失时阻断建单并回写失败原因，禁止以当天日期兜底
        if (po.getEtd() == null) {
            throw new BizException(ResultCode.PARAM_MISSING, "ETD预计开船日期为空, poNo=" + po.getPoNo());
        }
        // 产品对象 ID 为报关明细必填值，缺失时阻断建单并回写失败原因
        for (HeartPoItemDO item : items) {
            if (!StringUtils.hasText(item.getProductId())) {
                throw new BizException(ResultCode.PARAM_MISSING,
                        "CRM产品对象ID为空, lineNo=" + item.getLineNo() + ", pdCode=" + item.getPdCode());
            }
        }
        // 客户信用余额为合同级必填值，建单前必须已由信用余额阶段回写
        if (po.getCustomerBalance() == null) {
            throw new BizException(ResultCode.PARAM_MISSING,
                    "客户信用余额为空, 请先执行信用余额查询, poNo=" + po.getPoNo());
        }

        CrmContractAddRequest request = new CrmContractAddRequest();
        request.setCustomerCode(heartProperties.getCrm().getCustomerCode());
        request.setIsTrigger(heartProperties.getCrm().getIsTrigger());
        request.setTriggerEmployee(heartProperties.getCrm().getTriggerEmployee());
        request.setOwnerId(heartProperties.getCrm().getOwnerId());
        request.setContractDate(LocalDate.now().toString());
        request.setCurrencyType(HeartContractConstants.CURRENCY_CNY);
        request.setExchangeRate(HeartContractConstants.EXCHANGE_RATE_ONE);
        request.setExtFields(buildExtFields(po));
        request.setDetailList(items.stream().map(this::buildDetail).toList());
        request.setExtSlaveList(buildExtSlaveList(po, items, feeSplit));
        return request;
    }

    /**
     * 组装合同级自定义字段
     *
     * @param po PO 主表
     * @return 自定义字段
     */
    private Map<String, Object> buildExtFields(HeartPoDO po) {
        Map<String, Object> extFields = new LinkedHashMap<>(HeartContractConstants.FIXED_EXT_FIELDS);
        extFields.put(HeartContractConstants.FIELD_ATTACHMENT, buildAttachment(po));
        extFields.put(HeartContractConstants.FIELD_CLIENT_PO, po.getPoNo());
        extFields.put(HeartContractConstants.FIELD_CUSTOMER_BALANCE, toText(po.getCustomerBalance()));
        extFields.put(HeartContractConstants.FIELD_DISCHARGE_PORT, po.getPortOfDischargeId());
        extFields.put(HeartContractConstants.FIELD_DESTINATION, po.getDestinationId());
        extFields.put(HeartContractConstants.FIELD_CUSTOMS_PORT, po.getPortOfLoadingId());
        BigDecimal grossMargin = po.getGrossMarginRate() == null ? HeartContractConstants.GROSS_MARGIN_PLACEHOLDER : po.getGrossMarginRate();
        extFields.put(HeartContractConstants.FIELD_GROSS_MARGIN_A, toText(grossMargin));
        extFields.put(HeartContractConstants.FIELD_GROSS_MARGIN_B, toText(grossMargin));
        extFields.put(HeartContractConstants.FIELD_CAC_PO, po.getCrmPoNo());
        return extFields;
    }

    /**
     * 组装合同附件
     *
     * <p>CRM 要求该字段传字符串化 JSON 数组，形如
     * {@code [{"path":"https://...","name":"文件.png"}]}。</p>
     *
     * @param po PO 主表
     * @return 字符串化附件数组
     */
    private String buildAttachment(HeartPoDO po) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("path", po.getAttachmentUrl());
        file.put("name", resolveAttachmentName(po));
        return MAPPER.writeValueAsString(List.of(file));
    }

    /**
     * 从附件 URL 解析落盘文件名（URL 解码），解析失败时回退 PO 号
     *
     * @param po PO 主表
     * @return 附件文件名
     */
    private String resolveAttachmentName(HeartPoDO po) {
        String url = po.getAttachmentUrl();
        String name = URLDecoder.decode(url.substring(url.lastIndexOf('/') + 1), StandardCharsets.UTF_8);
        return StringUtils.hasText(name) ? name : po.getPoNo();
    }

    /**
     * 组装单条销售明细
     *
     * @param item 明细行
     * @return 销售明细
     */
    private CrmContractDetailItem buildDetail(HeartPoItemDO item) {
        if (!StringUtils.hasText(item.getPdCode())) {
            throw new BizException(ResultCode.PARAM_MISSING, "明细物料编码为空, lineNo=" + item.getLineNo());
        }
        if (!StringUtils.hasText(item.getBomVersionId())) {
            throw new BizException(ResultCode.PARAM_MISSING, "明细BOM版本为空, lineNo=" + item.getLineNo());
        }
        LineMetrics metrics = calculateLine(item);
        Map<String, Object> extFields = new LinkedHashMap<>(HeartContractConstants.FIXED_DETAIL_EXT_FIELDS);
        extFields.put(HeartBomConstants.FIELD_BOM_VERSION, item.getBomVersionId());
        extFields.put("field_ik73t__c", toText(metrics.actualPrice()));
        extFields.put("field_BVXk8__c", toText(metrics.lineAmount()));
        extFields.put("field_wdqjr__c", toText(item.getCostPrice() == null
                ? BigDecimal.ZERO : multiplyThousand(item.getCostPrice())));

        CrmContractDetailItem detail = new CrmContractDetailItem();
        detail.setPdCode(item.getPdCode());
        detail.setUnitName(HeartContractConstants.UNIT_NAME_KILOLITER);
        detail.setPdCount(metrics.pdCount());
        detail.setActualPrice(metrics.actualPrice());
        detail.setCurrencyType(HeartContractConstants.CURRENCY_CNY);
        detail.setExchangeRate(HeartContractConstants.EXCHANGE_RATE_ONE);
        detail.setExtFields(extFields);
        return detail;
    }

    /**
     * 组装从对象数据（出运计划、费用、报关明细）
     *
     * @param po       PO 主表
     * @param items    明细行
     * @param feeSplit 包干费拆分结果
     * @return 从对象数据
     */
    private Map<String, Object> buildExtSlaveList(HeartPoDO po, List<HeartPoItemDO> items, FeeSplit feeSplit) {
        List<Map<String, Object>> shipmentRows = new ArrayList<>(items.size());
        List<Map<String, Object>> customsRows = new ArrayList<>(items.size());
        BigDecimal usdSinosureTotal = BigDecimal.ZERO;
        for (HeartPoItemDO item : items) {
            LineMetrics metrics = calculateLine(item);
            shipmentRows.add(buildShipmentRow(po, item, metrics));
            customsRows.add(buildCustomsRow(item, metrics));
            usdSinosureTotal = usdSinosureTotal.add(zeroIfNull(item.getOtherFee()));
        }
        Map<String, Object> extSlaveList = new LinkedHashMap<>();
        extSlaveList.put(HeartContractConstants.OBJECT_SHIPMENT_PLAN, shipmentRows);
        extSlaveList.put(HeartContractConstants.OBJECT_FEE, buildFeeRows(feeSplit, usdSinosureTotal));
        extSlaveList.put(HeartContractConstants.OBJECT_CUSTOMS, customsRows);
        return extSlaveList;
    }

    /**
     * 组装出运计划行
     *
     * @param po      PO 主表
     * @param item    明细行
     * @param metrics 行计算结果
     * @return 出运计划行
     */
    private Map<String, Object> buildShipmentRow(HeartPoDO po, HeartPoItemDO item, LineMetrics metrics) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(HeartContractConstants.FIELD_SHIPMENT_ETD, po.getEtd().toString());
        row.put("field_VgRQI__c", StringUtils.hasText(item.getProductId()) ? item.getProductId() : item.getPdCode());
        row.put("field_KCPjb__c", toText(metrics.pdCount()));
        row.put("field_2AZ9H__c", toText(metrics.actualPrice()));
        row.put("field_PDoci__c", toText(metrics.lineAmount()));
        row.put("field_QeiRn__c", toText(metrics.lineAmount()));
        row.put("field_2nLx8__c", HeartContractConstants.SHIPMENT_RATE);
        row.put("currency_type", HeartContractConstants.CURRENCY_CNY);
        row.put("exchange_rate", HeartContractConstants.EXCHANGE_RATE_ONE);
        row.put("field_97r9V__c", toText(metrics.lineAmount()
                .multiply(HeartContractConstants.SHIPMENT_RATE).setScale(4, RoundingMode.HALF_UP)));
        return row;
    }

    /**
     * 组装报关明细行
     *
     * @param item    明细行
     * @param metrics 行计算结果
     * @return 报关明细行
     */
    private Map<String, Object> buildCustomsRow(HeartPoItemDO item, LineMetrics metrics) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("field_kpfT7__c", item.getProductId());
        row.put("field_o5i8Y__c", toText(metrics.actualPrice()));
        row.put("currency_type", HeartContractConstants.CURRENCY_CNY);
        row.put("exchange_rate", HeartContractConstants.EXCHANGE_RATE_ONE);
        return row;
    }

    /**
     * 组装费用行（包干费、信保费、订舱费）
     *
     * <p>包干费全额在提交 CRM 时拆分为 AIT 与 JYX 两笔：包干费行取 AIT 金额，
     * 订舱费行取 JYX 金额，二者之和等于表格口径的包干费总额。</p>
     * <p>信保费取在线表格「USD中信保」列（已按中信保 ÷ 6.7 计算）的合计，不再使用「中信保」列。</p>
     *
     * @param feeSplit         包干费拆分结果
     * @param usdSinosureTotal USD中信保合计
     * @return 费用行
     */
    private List<Map<String, Object>> buildFeeRows(FeeSplit feeSplit, BigDecimal usdSinosureTotal) {
        List<Map<String, Object>> rows = new ArrayList<>(3);
        rows.add(buildFeeRow(HeartContractConstants.FEE_TYPE_PACKAGE,
                feeSplit.ait().setScale(4, RoundingMode.HALF_UP), HeartContractConstants.SUPPLIER_PACKAGE));
        rows.add(buildFeeRow(HeartContractConstants.FEE_TYPE_INSURANCE,
                usdSinosureTotal.setScale(4, RoundingMode.HALF_UP), null));
        rows.add(buildFeeRow(HeartContractConstants.FEE_TYPE_BOOKING,
                feeSplit.jyx().setScale(4, RoundingMode.HALF_UP), HeartContractConstants.SUPPLIER_BOOKING));
        return rows;
    }

    /**
     * 组装单条费用行
     *
     * @param feeTypeId  费用类型 ID
     * @param amount     预算金额
     * @param supplierId 供应商 ID，可为空
     * @return 费用行
     */
    private Map<String, Object> buildFeeRow(String feeTypeId, BigDecimal amount, String supplierId) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("field_Gbeyu__c", feeTypeId);
        row.put("field_M0UBt__c", toText(amount));
        if (StringUtils.hasText(supplierId)) {
            row.put("field_0fU4o__c", supplierId);
        }
        row.put("currency_type", HeartContractConstants.CURRENCY_CNY);
        row.put("exchange_rate", HeartContractConstants.EXCHANGE_RATE_ONE);
        return row;
    }

    /**
     * 计算单行数量、单价与金额
     *
     * @param item 明细行
     * @return 行计算结果
     */
    private LineMetrics calculateLine(HeartPoItemDO item) {
        if (item.getLiters() == null || item.getUnitPrice() == null) {
            throw new BizException(ResultCode.PARAM_MISSING,
                    "明细数量或单价为空, lineNo=" + item.getLineNo());
        }
        BigDecimal pdCount = item.getLiters().divide(HeartContractConstants.LITER_PER_KILOLITER, 4, RoundingMode.HALF_UP);
        BigDecimal actualPrice = multiplyThousand(item.getUnitPrice());
        BigDecimal lineAmount = pdCount.multiply(actualPrice).setScale(4, RoundingMode.HALF_UP);
        return new LineMetrics(pdCount, actualPrice, lineAmount);
    }

    /**
     * 数值乘以 1000（L→千升口径的单价折算）
     *
     * @param value 原值
     * @return 折算后金额，保留 4 位小数
     */
    private BigDecimal multiplyThousand(BigDecimal value) {
        return value.multiply(HeartContractConstants.LITER_PER_KILOLITER).setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * 数值转字符串（去除末尾无意义的 0，避免科学计数法）
     *
     * @param value 数值
     * @return 字符串形式的数值
     */
    private String toText(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    /**
     * 空值转 0
     *
     * @param value 原值
     * @return 非空金额
     */
    private BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * 空值转空串并去除首尾空白
     *
     * @param value 原值
     * @return 处理后的字符串
     */
    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 保存建单请求快照
     *
     * @param poId    PO 主键
     * @param request 建单请求
     */
    private void savePayloadSnapshot(Long poId, CrmContractAddRequest request) {
        HeartPoDO update = new HeartPoDO();
        update.setId(poId);
        update.setCrmPayload(request);
        heartPoMapper.updateById(update);
    }

    /**
     * 保存包干费拆分金额（仅更新拆分两列，避免覆盖主表其他字段）
     *
     * @param poId  PO 主键
     * @param split 包干费拆分结果
     */
    private void saveFeeSplit(Long poId, FeeSplit split) {
        heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .set(HeartPoDO::getAitPackageFee, split.ait())
                .set(HeartPoDO::getJyxBookingFee, split.jyx()));
    }

    /**
     * 插入提交记录
     *
     * <p>attempt_no 取当前最大值 +1；认领机制已保证同一 PO 串行提交，
     * 仅在超时重领等极端场景下可能撞唯一键，此时重新取号再试一次。</p>
     *
     * @param po           PO 主表
     * @param request      请求报文
     * @param submitStatus 提交状态
     * @param errorMessage 错误信息
     * @param durationMs   耗时，可为空
     * @param traceId      链路 ID
     * @return 记录主键
     */
    private Long insertSubmitRecord(HeartPoDO po, Object request, String submitStatus, String errorMessage,
                                    Long durationMs, String traceId) {
        HeartOrderSubmitDO record = new HeartOrderSubmitDO();
        record.setPoId(po.getId());
        record.setSubmitStatus(submitStatus);
        record.setErrorMessage(truncate(errorMessage));
        record.setRequestPayload(request);
        record.setDurationMs(durationMs == null ? null : durationMs.intValue());
        record.setTraceId(traceId);
        record.setSubmittedAt(LocalDateTime.now());
        for (int i = 1; i <= 2; i++) {
            record.setId(null);
            record.setAttemptNo(nextAttemptNo(po.getId()));
            try {
                heartOrderSubmitMapper.insert(record);
                return record.getId();
            } catch (DuplicateKeyException e) {
                log.info("【{}】提交序号冲突，重新取号重试, poId={}, attemptNo={}, times={}",
                        LOG_BIZ, po.getId(), record.getAttemptNo(), i);
            }
        }
        throw new BizException(ResultCode.SYSTEM_ERROR, "提交记录序号冲突, poId=" + po.getId());
    }

    /**
     * 更新提交记录为终态
     *
     * @param recordId        记录主键
     * @param submitStatus    提交状态
     * @param response        CRM 响应，失败场景为空
     * @param responsePayload 响应报文
     * @param crmContractId   CRM 订单数据 ID
     * @param crmContractNo   CRM 订单编号
     * @param errorMessage    错误信息
     * @param durationMs      耗时
     */
    private void updateSubmitRecord(Long recordId, String submitStatus, CrmContractAddResponse response,
                                    Object responsePayload, String crmContractId, String crmContractNo,
                                    String errorMessage, long durationMs) {
        HeartOrderSubmitDO update = new HeartOrderSubmitDO();
        update.setId(recordId);
        update.setSubmitStatus(submitStatus);
        update.setCrmContractId(crmContractId);
        update.setCrmContractNo(crmContractNo);
        update.setErrorMessage(truncate(errorMessage));
        update.setResponsePayload(responsePayload);
        update.setDurationMs((int) durationMs);
        if (response != null) {
            update.setReturnCode(response.getReturnCode());
            update.setReturnMsg(truncate(response.getReturnMsg()));
        }
        heartOrderSubmitMapper.updateById(update);
    }

    /**
     * 计算下一次提交序号（当前最大值 +1）
     *
     * @param poId PO 主键
     * @return 提交序号
     */
    private int nextAttemptNo(Long poId) {
        List<Object> maxValues = heartOrderSubmitMapper.selectObjs(new QueryWrapper<HeartOrderSubmitDO>()
                .select("MAX(attempt_no)")
                .eq("po_id", poId));
        Object max = CollectionUtils.isEmpty(maxValues) ? null : maxValues.getFirst();
        return max == null ? 1 : ((Number) max).intValue() + 1;
    }

    /**
     * 建单失败处理：失败记录与状态回写在同一短事务内完成
     *
     * @param po             PO 主表
     * @param request        请求报文，可能为空
     * @param submitRecordId 已预写的提交记录主键，未预写时为空
     * @param message        失败原因
     * @param durationMs     耗时
     * @param traceId        链路 ID
     * @return 失败结果
     */
    private HeartOrderCreateResult fail(HeartPoDO po, Object request, Long submitRecordId, String message,
                                        long durationMs, String traceId) {
        try {
            localTransaction().executeWithoutResult(status -> {
                if (submitRecordId == null) {
                    insertSubmitRecord(po, request, HeartOrderConstants.RECORD_STATUS_FAILED,
                            message, durationMs, traceId);
                } else {
                    updateSubmitRecord(submitRecordId, HeartOrderConstants.RECORD_STATUS_FAILED,
                            null, null, null, null, message, durationMs);
                }
                markFailed(po.getId(), message);
            });
        } catch (Exception e) {
            log.error("【{}】失败记录落库/状态回写异常, poId={}, poNo={}", LOG_BIZ, po.getId(), po.getPoNo(), e);
            releaseClaim(po.getId(), po.getPoNo(), message);
        }
        return HeartOrderCreateResult.failed(message);
    }

    /**
     * 推进 PO 状态为已建单（提交次数已在认领时原子累加，此处不再累加）
     *
     * @param poId PO 主键
     */
    private void markOrderCreated(Long poId) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREATING)
                .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.ORDER_CREATED)
                .set(HeartPoDO::getFailReason, null));
        if (rows == 0) {
            log.info("【{}】状态推进未生效（状态已变更）, poId={}", LOG_BIZ, poId);
        }
    }

    /**
     * 回写失败原因并原子累加重试次数，同时释放认领（CREATING → PORT_RESOLVED）以便下一轮重试
     *
     * @param poId    PO 主键
     * @param message 失败原因
     */
    private void markFailed(Long poId, String message) {
        HeartPoDO latest = heartPoMapper.selectById(poId);
        String remark = latest == null ? null : latest.getRemark();
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREATING)
                .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PORT_RESOLVED)
                .set(HeartPoDO::getFailReason, truncate(message))
                .set(HeartPoDO::getRemark, mergeRemark(remark, message))
                .setSql("retry_count = retry_count + 1"));
        if (rows == 0) {
            log.info("【{}】失败状态回写未生效（状态已变更）, poId={}", LOG_BIZ, poId);
        }
    }

    /**
     * 释放认领：CREATING 回退为 PORT_RESOLVED，便于下一轮重试
     *
     * @param poId    PO 主键
     * @param poNo    PO 号
     * @param message 失败原因
     */
    private void releaseClaim(Long poId, String poNo, String message) {
        try {
            HeartPoDO latest = heartPoMapper.selectById(poId);
            String remark = latest == null ? null : latest.getRemark();
            heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                    .eq(HeartPoDO::getId, poId)
                    .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREATING)
                    .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PORT_RESOLVED)
                    .set(HeartPoDO::getFailReason, truncate(message))
                    .set(HeartPoDO::getRemark, mergeRemark(remark, message)));
        } catch (Exception e) {
            log.error("【{}】释放建单认领异常, poId={}, poNo={}", LOG_BIZ, poId, poNo, e);
        }
    }

    /**
     * 标记转人工：CRM 已建单但本地落库失败，禁止自动重试以避免重复建单
     *
     * @param poId    PO 主键
     * @param message 原因
     */
    private void markManualReview(Long poId, String message) {
        try {
            HeartPoDO latest = heartPoMapper.selectById(poId);
            String remark = latest == null ? null : latest.getRemark();
            heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                    .eq(HeartPoDO::getId, poId)
                    .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREATING)
                    .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.MANUAL_REVIEW)
                    .set(HeartPoDO::getFailReason, truncate(message))
                    .set(HeartPoDO::getRemark, mergeRemark(remark, message)));
        } catch (Exception e) {
            log.error("【{}】转人工标记异常, poId={}", LOG_BIZ, poId, e);
        }
    }

    /**
     * 组装响应快照
     *
     * @param response 响应对象
     * @param data     响应数据
     * @return 响应快照
     */
    private Map<String, Object> buildResponsePayload(CrmContractAddResponse response, JsonNode data) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("returnCode", response.getReturnCode());
        payload.put("returnMsg", response.getReturnMsg());
        payload.put("msgId", response.getMsgId());
        payload.put("responseData", data);
        return payload;
    }

    /**
     * 数组响应解包为首个元素
     *
     * @param data 响应数据
     * @return 业务对象节点
     */
    private JsonNode unwrapData(JsonNode data) {
        if (data != null && data.isArray() && !data.isEmpty()) {
            return data.get(0);
        }
        return data;
    }

    /**
     * 从节点中按候选字段名读取文本值
     *
     * @param node  节点
     * @param names 候选字段名
     * @return 文本值，未命中返回 null
     */
    private String textValue(JsonNode node, String... names) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && !value.isNull()) {
                return value.asString();
            }
        }
        return null;
    }

    /**
     * 获取链路 ID
     *
     * @return traceId
     */
    private String currentTraceId() {
        String traceId = MDC.get("traceId");
        if (!StringUtils.hasText(traceId)) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        return traceId;
    }

    /**
     * 截断超长文本
     *
     * @param text 原文本
     * @return 截断后文本
     */
    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() > FAIL_REASON_MAX_LENGTH ? text.substring(0, FAIL_REASON_MAX_LENGTH) : text;
    }

    /**
     * 合并备注：保留原有内容，已包含同一说明时不重复追加，超长按列宽截断
     *
     * @param remark   原备注
     * @param addition 追加说明
     * @return 合并后的备注
     */
    private String mergeRemark(String remark, String addition) {
        if (!StringUtils.hasText(addition)) {
            return remark;
        }
        String note = truncate(addition);
        if (!StringUtils.hasText(remark)) {
            return note;
        }
        if (remark.contains(note)) {
            return remark;
        }
        String merged = remark + HeartPoParseConstants.WARNING_SEPARATOR + note;
        return merged.length() > REMARK_MAX_LENGTH ? merged.substring(0, REMARK_MAX_LENGTH) : merged;
    }

    /**
     * 单行计算结果
     *
     * @param pdCount     千升数量
     * @param actualPrice 千升单价
     * @param lineAmount  行金额
     */
    private record LineMetrics(BigDecimal pdCount, BigDecimal actualPrice, BigDecimal lineAmount) {
    }

    /**
     * 包干费拆分结果
     *
     * @param ait 包干费中 AIT 承担金额
     * @param jyx 订舱费中 JYX 承担金额
     */
    private record FeeSplit(BigDecimal ait, BigDecimal jyx) {
    }
}
