package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.constant.heart.HeartOrderConstants;
import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.dto.heart.HeartOrderCreateResult;
import com.cacch.integration.common.dto.heart.HeartSheetOrderRow;
import com.cacch.integration.common.enums.heart.HeartProductSpecEnum;
import com.cacch.integration.common.event.heart.HeartPoBlockedEvent;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartOrderSubmitDO;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.entity.heart.HeartPoItemDO;
import com.cacch.integration.mapper.heart.HeartOrderSubmitMapper;
import com.cacch.integration.mapper.heart.HeartPoItemMapper;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.service.heart.api.IHeartAttachmentService;
import com.cacch.integration.service.heart.api.IHeartBomVersionService;
import com.cacch.integration.service.heart.api.IHeartCreditService;
import com.cacch.integration.service.heart.api.IHeartOrderCommitService;
import com.cacch.integration.service.heart.api.IHeartOrderCreateService;
import com.cacch.integration.service.heart.api.IHeartPortService;
import com.cacch.integration.service.heart.api.IHeartSerialNoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Heart 订单提交服务实现
 *
 * <p>「待建订单」在线表格数据落库（主表每 PO 一行、子表每明细一行），
 * 认领后依次补全港口/目的地、信用余额、BOM、附件，再调用新增合同接口。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartOrderCommitServiceImpl implements IHeartOrderCommitService {

    private static final String LOG_BIZ = HeartOrderLogConstants.LOG_BIZ;

    /**
     * 失败原因最大长度，与 {@code t_integration_crm_heart_po.fail_reason} 列长度一致
     */
    private static final int FAIL_REASON_MAX_LENGTH = 1000;

    private final HeartPoMapper heartPoMapper;

    private final HeartPoItemMapper heartPoItemMapper;

    private final HeartOrderSubmitMapper heartOrderSubmitMapper;

    private final IHeartPortService heartPortService;

    private final IHeartCreditService heartCreditService;

    private final IHeartBomVersionService heartBomVersionService;

    private final IHeartAttachmentService heartAttachmentService;

    private final IHeartOrderCreateService heartOrderCreateService;

    private final IHeartSerialNoService heartSerialNoService;

    private final ApplicationEventPublisher applicationEventPublisher;

    private final PlatformTransactionManager transactionManager;

    @Override
    public Long upsertFromSheet(List<HeartSheetOrderRow> rows) {
        if (CollectionUtils.isEmpty(rows)) {
            log.info("【{}】在线表格落库终止：表格行为空", LOG_BIZ);
            throw new BizException(ResultCode.PARAM_MISSING, "表格行不能为空");
        }
        HeartSheetOrderRow first = rows.getFirst();
        String poNo = first.cell(HeartOrderConstants.SHEET_COL_PO);
        if (!StringUtils.hasText(poNo)) {
            log.info("【{}】在线表格落库终止：PO 号为空, 行号={}", LOG_BIZ, first.rowIndex());
            throw new BizException(ResultCode.PARAM_INVALID, "PO 号为空, 行号=" + first.rowIndex());
        }
        HeartPoDO existing = selectByPoNo(poNo);
        HeartPoDO po = existing == null ? new HeartPoDO() : existing;
        if (existing == null) {
            po.setId(IdWorker.getId());
        }
        fillPo(po, rows);
        // 物料编码按产品名称本地对照表解析，不依赖远程调用
        Map<String, String> pdCodeByNames = resolvePdCodeByNames(rows);
        List<HeartPoItemDO> items = buildItems(po.getId(), rows, pdCodeByNames);
        // 主表与子表在同一短事务内落库，避免只写入一半
        localTransaction().executeWithoutResult(status -> {
            heartPoMapper.upsertFromSheet(po);
            for (HeartPoItemDO item : items) {
                heartPoItemMapper.upsertFromSheet(item);
            }
            // 明细行数减少时，逻辑删除多余的历史明细
            heartPoItemMapper.delete(Wrappers.<HeartPoItemDO>lambdaQuery()
                    .eq(HeartPoItemDO::getPoId, po.getId())
                    .gt(HeartPoItemDO::getLineNo, items.size()));
        });
        log.info("【{}】在线表格数据落库完成, poId={}, poNo={}, 明细行数={}, 新增PO={}",
                LOG_BIZ, po.getId(), poNo, items.size(), existing == null);
        return po.getId();
    }

    @Override
    public boolean tryClaim(Long poId, String claimToken) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .and(w -> w.isNull(HeartPoDO::getClaimToken)
                        .or()
                        .lt(HeartPoDO::getClaimAt, LocalDateTime.now().minusMinutes(HeartOrderConstants.CREATE_CLAIM_TIMEOUT_MINUTES)))
                .set(HeartPoDO::getClaimToken, claimToken)
                .set(HeartPoDO::getClaimAt, LocalDateTime.now()));
        return rows > 0;
    }

    @Override
    public HeartOrderCreateResult completeAndCreate(String roundId, Long poId, String claimToken, LocalDateTime orderTime) {
        HeartPoDO po = heartPoMapper.selectById(poId);
        if (po == null) {
            log.info("【{}】建单终止：PO 不存在, poId={}", LOG_BIZ, poId);
            return HeartOrderCreateResult.failed("PO 不存在, poId=" + poId);
        }
        if (!Objects.equals(claimToken, po.getClaimToken())) {
            log.info("【{}】建单终止：认领已失效, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo());
            return new HeartOrderCreateResult(true, true, "认领已失效，跳过", null, null);
        }
        updateOrderStatus(poId, claimToken, HeartOrderConstants.ORDER_STATUS_PROCESSING, null, null);
        if (hasProcessingSubmitRecord(poId)) {
            // 上次建单调用结果未知（进程中断残留），自动重试可能重复建单，转人工核对
            log.error("【{}】建单转人工：存在处理中的建单提交记录, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo());
            heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                    .eq(HeartPoDO::getId, poId)
                    .eq(HeartPoDO::getClaimToken, claimToken)
                    .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.MANUAL_REVIEW));
            return fail(roundId, po, claimToken, "存在处理中的建单提交记录，上次建单结果未知，需人工核对", true);
        }
        HeartOrderCreateResult result;
        // 记录当前执行步骤，步骤内抛出异常时在失败原因中标明，便于定位
        String step = "港口解析";
        try {
            String reason = heartPortService.resolveAndSavePorts(poId);
            if (StringUtils.hasText(reason)) {
                return fail(roundId, po, claimToken, "港口解析失败: " + reason, false);
            }
            step = "信用余额获取";
            reason = heartCreditService.resolveAndSaveCredit(poId);
            if (StringUtils.hasText(reason)) {
                return fail(roundId, po, claimToken, "信用余额获取失败: " + reason, false);
            }
            step = "BOM 版本获取";
            reason = heartBomVersionService.resolveAndSaveBomVersions(poId);
            if (StringUtils.hasText(reason)) {
                return fail(roundId, po, claimToken, "BOM 版本获取失败: " + reason, false);
            }
            step = "附件获取";
            heartAttachmentService.resolveAndSaveAttachment(poId);
            step = "CRM PO号取号";
            heartSerialNoService.acquireCrmPoNo(poId);
            step = "CRM 建单";
            result = heartOrderCreateService.createOrder(poId);
        } catch (BizException e) {
            log.error("【{}】建单前置补全失败, poId={}, poNo={}, step={}, error={}",
                    LOG_BIZ, poId, po.getPoNo(), step, e.getMessage());
            return fail(roundId, po, claimToken, step + "失败: " + e.getMessage(), false);
        }
        if (result == null) {
            return fail(roundId, po, claimToken, "建单结果为空", false);
        }
        boolean created = (result.success() && !result.skipped())
                || (result.skipped() && StringUtils.hasText(result.crmContractNo()));
        if (created) {
            updateOrderStatus(poId, claimToken, HeartOrderConstants.ORDER_STATUS_CREATED, null, orderTime);
            log.info("【{}】建单成功, poId={}, poNo={}, crmContractNo={}, orderTime={}",
                    LOG_BIZ, poId, po.getPoNo(), result.crmContractNo(), orderTime);
            return result;
        }
        if (result.skipped()) {
            log.info("【{}】建单跳过, poId={}, poNo={}, message={}", LOG_BIZ, poId, po.getPoNo(), result.message());
            return result;
        }
        return fail(roundId, po, claimToken, result.message(), false);
    }

    @Override
    public void releaseClaim(Long poId, String claimToken) {
        if (poId == null) {
            return;
        }
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .eq(HeartPoDO::getClaimToken, claimToken)
                .set(HeartPoDO::getClaimToken, null)
                .set(HeartPoDO::getClaimAt, null));
        if (rows == 0) {
            log.info("【{}】释放认领未生效（认领已被其他任务接管）, poId={}, claimToken={}", LOG_BIZ, poId, claimToken);
        }
    }

    @Override
    public Long findPoId(String poNo) {
        HeartPoDO po = selectByPoNo(poNo);
        return po == null ? null : po.getId();
    }

    /**
     * 按 PO 号查询未删除的 PO
     *
     * @param poNo PO 号
     * @return PO，不存在时返回 {@code null}
     */
    private HeartPoDO selectByPoNo(String poNo) {
        return heartPoMapper.selectOne(Wrappers.<HeartPoDO>lambdaQuery()
                .eq(HeartPoDO::getPoNo, poNo)
                .last("LIMIT 1"));
    }

    /**
     * 更新订单状态，仅在认领仍归属本令牌时生效
     *
     * @param poId           PO 主键
     * @param claimToken     认领令牌
     * @param orderStatus    订单状态
     * @param failReason     失败原因，为 {@code null} 时不更新
     * @param orderCreatedAt 建单时间，为 {@code null} 时不更新
     */
    private void updateOrderStatus(Long poId, String claimToken, String orderStatus, String failReason, LocalDateTime orderCreatedAt) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .eq(HeartPoDO::getClaimToken, claimToken)
                .set(HeartPoDO::getOrderStatus, orderStatus)
                .set(failReason != null, HeartPoDO::getFailReason, failReason)
                .set(orderCreatedAt != null, HeartPoDO::getOrderCreatedAt, orderCreatedAt));
        if (rows == 0) {
            log.info("【{}】订单状态更新未生效（认领已被其他任务接管）, poId={}, orderStatus={}", LOG_BIZ, poId, orderStatus);
        }
    }

    /**
     * 是否存在处理中的建单提交记录
     *
     * @param poId PO 主键
     * @return 存在返回 {@code true}
     */
    private boolean hasProcessingSubmitRecord(Long poId) {
        return heartOrderSubmitMapper.selectCount(Wrappers.<HeartOrderSubmitDO>lambdaQuery()
                .eq(HeartOrderSubmitDO::getPoId, poId)
                .eq(HeartOrderSubmitDO::getSubmitStatus, HeartOrderConstants.RECORD_STATUS_PROCESSING)) > 0;
    }

    /**
     * 标记建单失败并发布告警事件
     *
     * @param roundId      轮次标识
     * @param po           PO
     * @param claimToken   认领令牌
     * @param message      失败原因
     * @param manualReview 是否需人工核对
     * @return 失败结果
     */
    private HeartOrderCreateResult fail(String roundId, HeartPoDO po, String claimToken, String message, boolean manualReview) {
        String reason = truncate(message);
        updateOrderStatus(po.getId(), claimToken, HeartOrderConstants.ORDER_STATUS_CREATE_FAILED, reason, null);
        log.error("【{}】建单失败, poId={}, poNo={}, manualReview={}, reason={}",
                LOG_BIZ, po.getId(), po.getPoNo(), manualReview, reason);
        applicationEventPublisher.publishEvent(new HeartPoBlockedEvent(roundId, po.getPoNo(), po.getCacPoNo(),
                HeartOrderConstants.ORDER_STATUS_CREATE_FAILED, reason, manualReview));
        return HeartOrderCreateResult.failed(reason);
    }

    /**
     * 截断失败原因到列最大长度
     *
     * @param reason 失败原因
     * @return 截断后的失败原因
     */
    private String truncate(String reason) {
        if (reason == null) {
            return "";
        }
        return reason.length() <= FAIL_REASON_MAX_LENGTH ? reason : reason.substring(0, FAIL_REASON_MAX_LENGTH);
    }

    /**
     * 将表格首行及明细合计填充到 PO 主表
     *
     * @param po   PO 主表对象
     * @param rows 同一 PO 的全部明细行
     */
    private void fillPo(HeartPoDO po, List<HeartSheetOrderRow> rows) {
        HeartSheetOrderRow first = rows.getFirst();
        String portOfDischarge = first.cell(HeartOrderConstants.SHEET_COL_PORT_OF_DISCHARGE);
        po.setPoNo(first.cell(HeartOrderConstants.SHEET_COL_PO));
        po.setCacPoNo(first.cell(HeartOrderConstants.SHEET_COL_CAC_PO));
        po.setPortOfLoading(first.cell(HeartOrderConstants.SHEET_COL_PORT_OF_LOADING));
        po.setPortOfDischarge(portOfDischarge);
        // 表格无单独的目的地列，以目的港作为目的地
        po.setDestinationName(portOfDischarge);
        po.setShippingLine(first.cell(HeartOrderConstants.SHEET_COL_SHIPPING_LINE));
        po.setContainerType(first.cell(HeartOrderConstants.SHEET_COL_CONTAINER));
        po.setPackingType(first.cell(HeartOrderConstants.SHEET_COL_PACKING_TYPE));
        po.setRemark(first.cell(HeartOrderConstants.SHEET_COL_REMARK));
        po.setEtd(parseDate(first.cell(HeartOrderConstants.SHEET_COL_ETD)));
        po.setOrderStatus(first.cell(HeartOrderConstants.SHEET_COL_ORDER_STATUS));
        po.setGrossMarginRate(percent(first.cell(HeartOrderConstants.SHEET_COL_GROSS_MARGIN_RATE)));
        po.setSettlementUnitPrice(decimal(first.cell(HeartOrderConstants.SHEET_COL_SETTLEMENT_UNIT_PRICE)));
        po.setUsdGrossProfit(decimal(first.cell(HeartOrderConstants.SHEET_COL_USD_GROSS_PROFIT)));
        po.setUsdAssessPrice(decimal(first.cell(HeartOrderConstants.SHEET_COL_USD_ASSESSMENT_PRICE)));
        po.setTotalCartons(sum(rows, HeartOrderConstants.SHEET_COL_CARTONS));
        po.setTotalLiters(sum(rows, HeartOrderConstants.SHEET_COL_LITERS));
        po.setTotalVolume(sum(rows, HeartOrderConstants.SHEET_COL_VOLUME));
        po.setTotalAmount(sum(rows, HeartOrderConstants.SHEET_COL_AMOUNT));
        po.setTotalCost(sum(rows, HeartOrderConstants.SHEET_COL_TOTAL_FEE));
        po.setTotalGrossProfit(sum(rows, HeartOrderConstants.SHEET_COL_GROSS_PROFIT));
    }

    /**
     * 将表格明细行转换为 PO 子表对象
     *
     * @param poId          PO 主键
     * @param rows          同一 PO 的全部明细行
     * @param pdCodeByNames 产品名称对应的 CRM 物料编码
     * @return 子表对象列表，行号按表格行序从 1 开始
     */
    private List<HeartPoItemDO> buildItems(Long poId, List<HeartSheetOrderRow> rows, Map<String, String> pdCodeByNames) {
        List<HeartPoItemDO> items = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            HeartSheetOrderRow row = rows.get(i);
            HeartPoItemDO item = new HeartPoItemDO();
            item.setId(IdWorker.getId());
            item.setPoId(poId);
            item.setLineNo(i + 1);
            String productName = row.cell(HeartOrderConstants.SHEET_COL_PRODUCT_NAME);
            item.setProductName(productName);
            String pdCode = StringUtils.hasText(productName) ? pdCodeByNames.get(productName) : null;
            item.setPdCode(pdCode);
            if (pdCode == null) {
                log.info("【{}】产品名称未匹配到 CRM 物料编码, poId={}, lineNo={}, productName={}", LOG_BIZ, poId, i + 1, productName);
            }
            item.setSpec(row.cell(HeartOrderConstants.SHEET_COL_SPEC));
            item.setCartonCount(decimal(row.cell(HeartOrderConstants.SHEET_COL_CARTONS)));
            item.setLiters(decimal(row.cell(HeartOrderConstants.SHEET_COL_LITERS)));
            item.setUnitPrice(decimal(row.cell(HeartOrderConstants.SHEET_COL_UNIT_PRICE)));
            item.setAmount(decimal(row.cell(HeartOrderConstants.SHEET_COL_AMOUNT)));
            item.setDensity(decimal(row.cell(HeartOrderConstants.SHEET_COL_DENSITY)));
            item.setNetWeight(decimal(row.cell(HeartOrderConstants.SHEET_COL_NET_WEIGHT)));
            item.setNetWeightWithCarton(decimal(row.cell(HeartOrderConstants.SHEET_COL_NET_WEIGHT_WITH_CARTON)));
            item.setVolume(decimal(row.cell(HeartOrderConstants.SHEET_COL_VOLUME)));
            item.setCartonGrossWeight(decimal(row.cell(HeartOrderConstants.SHEET_COL_CARTON_GROSS_WEIGHT)));
            item.setGrossWeight(decimal(row.cell(HeartOrderConstants.SHEET_COL_GROSS_WEIGHT)));
            item.setEmptyCartonSets(decimal(row.cell(HeartOrderConstants.SHEET_COL_EMPTY_CARTONS)));
            item.setGrossWeightWithExtraCarton(decimal(row.cell(HeartOrderConstants.SHEET_COL_GROSS_WEIGHT_WITH_CARTON)));
            item.setCostPrice(decimal(row.cell(HeartOrderConstants.SHEET_COL_COST_PRICE)));
            item.setNoPalletUnitPrice(decimal(row.cell(HeartOrderConstants.SHEET_COL_UNIT_PRICE_NO_PALLET)));
            item.setPackageFee(decimal(row.cell(HeartOrderConstants.SHEET_COL_LUMP_SUM_FEE)));
            item.setCreditInsuranceFee(decimal(row.cell(HeartOrderConstants.SHEET_COL_SINOSURE)));
            item.setOtherFee(decimal(row.cell(HeartOrderConstants.SHEET_COL_OTHER_FEE)));
            item.setCostTotal(decimal(row.cell(HeartOrderConstants.SHEET_COL_TOTAL_FEE)));
            item.setGrossProfit(decimal(row.cell(HeartOrderConstants.SHEET_COL_GROSS_PROFIT)));
            item.setGrossMarginRate(percent(row.cell(HeartOrderConstants.SHEET_COL_GROSS_MARGIN_RATE)));
            item.setRemark(row.cell(HeartOrderConstants.SHEET_COL_REMARK));
            items.add(item);
        }
        return items;
    }

    /**
     * 按产品名称解析物料编码
     *
     * <p>以 {@link HeartProductSpecEnum} 本地对照表为准，未命中时不编造编码，返回映射中不含该名称。</p>
     *
     * @param rows 同一 PO 的全部明细行
     * @return 物料编码映射，键为表格产品名称原值
     */
    private Map<String, String> resolvePdCodeByNames(List<HeartSheetOrderRow> rows) {
        Map<String, String> pdCodeByNames = new HashMap<>();
        for (HeartSheetOrderRow row : rows) {
            String productName = row.cell(HeartOrderConstants.SHEET_COL_PRODUCT_NAME);
            if (!StringUtils.hasText(productName) || pdCodeByNames.containsKey(productName)) {
                continue;
            }
            HeartProductSpecEnum product = HeartProductSpecEnum.of(productName);
            if (product == null) {
                log.info("【{}】产品名称未命中物料编码对照表, productName={}", LOG_BIZ, productName);
                continue;
            }
            pdCodeByNames.put(productName, product.getPdCode());
        }
        return pdCodeByNames;
    }

    /**
     * 解析表格数值，去除千分位逗号
     *
     * @param text 表格文本
     * @return 数值，为空或格式非法时返回 {@code null}
     */
    private BigDecimal decimal(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            return new BigDecimal(text.replace(",", "").trim());
        } catch (NumberFormatException e) {
            log.info("【{}】表格数值格式非法, 已按空值处理, text={}", LOG_BIZ, text);
            return null;
        }
    }

    /**
     * 解析表格百分比（如 {@code 3.16%} 转为 {@code 0.0316}）
     *
     * @param text 表格文本
     * @return 小数值，为空或格式非法时返回 {@code null}
     */
    private BigDecimal percent(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String value = text.trim();
        if (!value.endsWith("%")) {
            return decimal(value);
        }
        BigDecimal number = decimal(value.substring(0, value.length() - 1));
        return number == null ? null : number.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
    }

    /**
     * 汇总同一 PO 各明细行的数值
     *
     * @param rows  同一 PO 的全部明细行
     * @param title 列名
     * @return 合计值，全部为空时返回 {@code null}
     */
    private BigDecimal sum(List<HeartSheetOrderRow> rows, String title) {
        BigDecimal total = null;
        for (HeartSheetOrderRow row : rows) {
            BigDecimal value = decimal(row.cell(title));
            if (value != null) {
                total = total == null ? value : total.add(value);
            }
        }
        return total;
    }

    /**
     * 解析表格日期（取年、月、日部分，兼容 {@code yyyy-MM-dd}、{@code yyyy/M/d} 及带时间的写法）
     *
     * @param text 表格文本
     * @return 日期，为空或格式非法时返回 {@code null}
     */
    private LocalDate parseDate(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String[] parts = text.trim().split("[ T]+")[0].split("[-/.]");
        try {
            return LocalDate.of(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()),
                    Integer.parseInt(parts[2].trim()));
        } catch (RuntimeException e) {
            log.info("【{}】表格日期格式非法, 已按空值处理, text={}", LOG_BIZ, text);
            return null;
        }
    }

    /**
     * 本地短事务模板（写操作，超时 30 秒）
     *
     * @return 事务模板
     */
    private TransactionTemplate localTransaction() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setTimeout(30);
        return template;
    }
}
