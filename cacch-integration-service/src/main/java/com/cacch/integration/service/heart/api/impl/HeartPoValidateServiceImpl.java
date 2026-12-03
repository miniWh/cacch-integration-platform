package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.constant.heart.HeartPoRuleConstants;
import com.cacch.integration.common.constant.heart.HeartPoRuleLogConstants;
import com.cacch.integration.common.event.heart.HeartPoBlockedEvent;
import com.cacch.integration.common.event.heart.HeartPoValidateFailedEvent;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.entity.heart.HeartPoItemDO;
import com.cacch.integration.mapper.heart.HeartPoItemMapper;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.service.heart.api.IHeartPoValidateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Heart PO 规则校验服务实现
 *
 * <p>校验项与处理口径：</p>
 * <ol>
 *   <li>物料编码由规格对照 {@code HeartProductSpecEnum} 回填，仅做非空、13 位数字格式校验；</li>
 *   <li>箱数 × 单箱量必须等于明细升数，单箱量缺失时跳过该项并记备注；</li>
 *   <li>行金额 = 升数 × 单价，明细合计 = PO 总额，超出容差转人工；</li>
 *   <li>港口仅去除首尾空白，识别不到即留空并转人工；</li>
 *   <li>按启运港 + 柜型取包干费，按配置公式计算中信保；</li>
 *   <li>毛利率按汇总值重算，成本价缺失时跳过重算并记备注。</li>
 * </ol>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartPoValidateServiceImpl implements IHeartPoValidateService {

    private static final String LOG_BIZ = HeartPoRuleLogConstants.LOG_BIZ;

    private final HeartPoMapper heartPoMapper;

    private final HeartPoItemMapper heartPoItemMapper;

    private final HeartProperties heartProperties;

    private final PlatformTransactionManager transactionManager;

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public int validatePendingPos(int maxPerRound, String roundId) {
        int limit = maxPerRound <= 0 ? HeartPoRuleConstants.VALIDATE_MAX_PER_ROUND : maxPerRound;
        List<HeartPoDO> pending = heartPoMapper.selectList(Wrappers.<HeartPoDO>lambdaQuery()
                .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PARSED)
                .orderByAsc(HeartPoDO::getCreatedAt)
                .last("LIMIT " + limit));
        if (pending.isEmpty()) {
            log.info("【{}】无待校验 PO, 跳过", LOG_BIZ);
            return 0;
        }
        log.info("【{}】开始规则校验, 待校验 {} 条", LOG_BIZ, pending.size());
        int passed = 0;
        for (HeartPoDO po : pending) {
            try {
                if (validateOne(po, roundId, true).isEmpty()) {
                    passed++;
                }
            } catch (Exception e) {
                // 异常保留 PARSED 状态，下一轮重试；不阻塞同批其余 PO
                log.info("【{}】单条 PO 校验异常, 保留待校验状态等待下轮, poId={}, poNo={}, reason={}",
                        LOG_BIZ, po.getId(), po.getPoNo(), e.getMessage());
                log.error("【{}】单条 PO 校验失败, poId={}, poNo={}", LOG_BIZ, po.getId(), po.getPoNo(), e);
                applicationEventPublisher.publishEvent(new HeartPoValidateFailedEvent(roundId, po.getPoNo(), e.getMessage()));
            }
        }
        log.info("【{}】规则校验完成, 待校验 {} 条, 通过 {} 条", LOG_BIZ, pending.size(), passed);
        return passed;
    }

    /**
     * 校验指定 PO，不推进处理状态（临时测试接口使用）
     *
     * @param poId PO 主键
     * @return 不通过原因列表；校验通过时返回空列表
     */
    @Override
    public List<String> validateForTest(Long poId) {
        HeartPoDO po = heartPoMapper.selectById(poId);
        if (po == null) {
            log.info("【{}】待校验 PO 不存在, poId={}", LOG_BIZ, poId);
            return List.of("PO 不存在, poId=" + poId);
        }
        log.info("【{}】开始测试校验(不推进状态), poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo());
        return validateOne(po, null, false);
    }

    /**
     * 校验单个 PO
     *
     * @param po            PO 主表
     * @param roundId       轮次标识，测试模式为空
     * @param advanceStatus 是否推进状态：正式校验为 {@code true}，测试校验为 {@code false}
     * @return 不通过原因列表；校验通过时返回空列表
     */
    private List<String> validateOne(HeartPoDO po, String roundId, boolean advanceStatus) {
        List<HeartPoItemDO> items = heartPoItemMapper.selectList(Wrappers.<HeartPoItemDO>lambdaQuery()
                .eq(HeartPoItemDO::getPoId, po.getId())
                .orderByAsc(HeartPoItemDO::getLineNo));
        if (items.isEmpty()) {
            List<String> reasons = List.of("PO 明细为空");
            markManualReview(po, reasons, roundId, advanceStatus);
            return reasons;
        }

        List<String> reasons = new ArrayList<>();
        String portOfLoading = normalizePort(po.getPortOfLoading());
        String portOfDischarge = normalizePort(po.getPortOfDischarge());
        String destinationName = normalizePort(po.getDestinationName());
        if (!StringUtils.hasText(portOfLoading)) {
            reasons.add("启运港为空, 无法解析港口对象");
        }
        if (!StringUtils.hasText(destinationName)) {
            reasons.add("目的地为空, 无法解析目的港与目的地对象, 请人工补录后重新执行");
        }
        boolean destinationCountryMissing = !StringUtils.hasText(po.getDestinationCountry());
        BigDecimal packageFee = resolvePackageFee(portOfLoading, po.getContainerType());

        BigDecimal tolerance = amountTolerance();
        BigDecimal totalCartons = BigDecimal.ZERO;
        BigDecimal totalLiters = BigDecimal.ZERO;
        BigDecimal totalAmount = BigDecimal.ZERO;
        boolean unitsPerCartonMissing = false;
        for (HeartPoItemDO item : items) {
            String line = "第 " + item.getLineNo() + " 行";
            if (!StringUtils.hasText(item.getProductName())) {
                reasons.add(line + "产品名称为空");
            }
            String pdCode = StringUtils.hasText(item.getPdCode()) ? item.getPdCode().trim() : null;
            if (pdCode == null) {
                String spec = StringUtils.hasText(item.getProductName()) ? item.getProductName().trim() : null;
                reasons.add(spec == null
                        ? line + "物料编码为空"
                        : line + "产品规格 " + spec + " 未匹配到物料编码, 请人工维护");
            } else if (!pdCode.matches("\\d{" + HeartPoRuleConstants.PRODUCT_CODE_LENGTH + "}")) {
                reasons.add(line + "物料编码格式非 " + HeartPoRuleConstants.PRODUCT_CODE_LENGTH
                        + " 位数字: " + pdCode);
            }
            BigDecimal cartons = item.getCartonCount();
            BigDecimal liters = item.getLiters();
            BigDecimal unitsPerCarton = item.getUnitsPerCarton();
            if (cartons == null || cartons.signum() <= 0) {
                reasons.add(line + "箱数为空或非正数");
            }
            if (liters == null || liters.signum() <= 0) {
                reasons.add(line + "升数为空或非正数");
            }
            if (unitsPerCarton == null || unitsPerCarton.signum() <= 0) {
                unitsPerCartonMissing = true;
            } else if (cartons != null && cartons.signum() > 0 && liters != null && liters.signum() > 0) {
                // 升数按整数口径比对，避免单箱量保留两位后产生 0.01 级误判
                BigDecimal expectedLiters = cartons.multiply(unitsPerCarton).setScale(0, RoundingMode.HALF_UP);
                if (expectedLiters.subtract(liters).abs().compareTo(HeartPoRuleConstants.LITERS_TOLERANCE) > 0) {
                    reasons.add(line + "箱数×单箱量与升数不一致: 箱数=" + toPlain(cartons)
                            + ", 单箱量=" + toPlain(unitsPerCarton) + "L, 升数=" + toPlain(liters));
                }
            }
            BigDecimal unitPrice = item.getUnitPrice();
            if (unitPrice == null) {
                reasons.add(line + "单价为空");
            } else if (liters != null && liters.signum() > 0) {
                BigDecimal expectedAmount = liters.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
                if (item.getAmount() == null) {
                    item.setAmount(expectedAmount);
                } else if (item.getAmount().subtract(expectedAmount).abs().compareTo(tolerance) > 0) {
                    reasons.add(line + "金额与数量×单价不一致: 金额=" + toPlain(item.getAmount())
                            + ", 计算值=" + toPlain(expectedAmount));
                }
            }
            if (cartons != null) {
                totalCartons = totalCartons.add(cartons);
            }
            if (liters != null) {
                totalLiters = totalLiters.add(liters);
            }
            if (item.getAmount() != null) {
                totalAmount = totalAmount.add(item.getAmount());
            }
        }

        if (po.getTotalAmount() == null) {
            po.setTotalAmount(totalAmount);
        } else if (po.getTotalAmount().subtract(totalAmount).abs().compareTo(tolerance) > 0) {
            reasons.add("PO 总金额与明细金额合计不一致: 总金额=" + toPlain(po.getTotalAmount())
                    + ", 明细合计=" + toPlain(totalAmount));
        }

        if (!reasons.isEmpty()) {
            markManualReview(po, reasons, roundId, advanceStatus);
            return reasons;
        }

        // 费用与毛利：包干费、中信保挂首行，保证费用合计口径不变
        BigDecimal insuranceFee = calcInsuranceFee(totalAmount);
        BigDecimal productCost = BigDecimal.ZERO;
        boolean costMissing = false;
        for (HeartPoItemDO item : items) {
            if (item.getCostPrice() == null || item.getCostPrice().signum() <= 0) {
                costMissing = true;
                continue;
            }
            productCost = productCost.add(item.getCostPrice().multiply(item.getLiters()));
        }
        BigDecimal totalCost = null;
        BigDecimal grossProfit = null;
        BigDecimal grossMarginRate = null;
        if (!costMissing) {
            totalCost = productCost.add(packageFee == null ? BigDecimal.ZERO : packageFee).add(insuranceFee);
            grossProfit = totalAmount.subtract(totalCost);
            if (totalAmount.signum() != 0) {
                grossMarginRate = grossProfit.divide(totalAmount, grossMarginScale(), RoundingMode.HALF_UP);
            }
        }

        HeartPoItemDO feeItem = items.getFirst();
        feeItem.setPackageFee(packageFee);
        feeItem.setCreditInsuranceFee(insuranceFee);

        String remark = buildRemark(po.getRemark(), costMissing, packageFee == null, unitsPerCartonMissing,
                destinationCountryMissing);

        final BigDecimal finalTotalCartons = totalCartons;
        final BigDecimal finalTotalLiters = totalLiters.setScale(0, RoundingMode.HALF_UP);
        final BigDecimal finalTotalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP);
        final BigDecimal finalPackageFee = packageFee;
        final BigDecimal finalInsuranceFee = insuranceFee;
        final BigDecimal finalTotalCost = totalCost;
        final BigDecimal finalGrossProfit = grossProfit;
        final BigDecimal finalGrossMarginRate = grossMarginRate;
        final String finalPortOfLoading = portOfLoading;
        final String finalPortOfDischarge = portOfDischarge;
        final String finalDestinationName = destinationName;
        final String finalRemark = remark;

        TransactionTemplate template = new TransactionTemplate(transactionManager);
        Integer rows = template.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            for (HeartPoItemDO item : items) {
                if (finalTotalCost != null && item.getCostPrice() != null) {
                    BigDecimal itemCost = item.getCostPrice().multiply(item.getLiters());
                    if (item == feeItem) {
                        itemCost = itemCost.add(finalPackageFee).add(finalInsuranceFee);
                    }
                    item.setCostTotal(itemCost);
                    BigDecimal itemProfit = item.getAmount().subtract(itemCost);
                    item.setGrossProfit(itemProfit);
                    if (item.getAmount().signum() != 0) {
                        item.setGrossMarginRate(itemProfit.divide(item.getAmount(),
                                grossMarginScale(), RoundingMode.HALF_UP));
                    }
                }
                item.setUpdatedAt(now);
                heartPoItemMapper.updateById(item);
            }
            LambdaUpdateWrapper<HeartPoDO> update = Wrappers.<HeartPoDO>lambdaUpdate()
                    .eq(HeartPoDO::getId, po.getId());
            if (advanceStatus) {
                update.eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PARSED)
                        .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CUSTOMER_RESOLVED);
            }
            return heartPoMapper.update(null, update
                    .set(HeartPoDO::getPortOfLoading, finalPortOfLoading)
                    .set(HeartPoDO::getPortOfDischarge, finalPortOfDischarge)
                    .set(HeartPoDO::getDestinationName, finalDestinationName)
                    .set(HeartPoDO::getTotalCartons, finalTotalCartons)
                    .set(HeartPoDO::getTotalLiters, finalTotalLiters)
                    .set(HeartPoDO::getTotalAmount, finalTotalAmount)
                    .set(HeartPoDO::getTotalCost, finalTotalCost)
                    .set(HeartPoDO::getTotalGrossProfit, finalGrossProfit)
                    .set(HeartPoDO::getGrossMarginRate, finalGrossMarginRate)
                    .set(HeartPoDO::getRemark, finalRemark)
                    .set(HeartPoDO::getFailReason, null)
                    .set(HeartPoDO::getUpdatedAt, now));
        });
        if (rows == null || rows == 0) {
            log.info("【{}】PO 校验通过但状态已被并发推进, 跳过回写, poId={}, poNo={}",
                    LOG_BIZ, po.getId(), po.getPoNo());
            return advanceStatus ? List.of("PO 状态已被并发推进, 本次未回写") : List.of();
        }
        log.info("【{}】PO 规则校验通过, poId={}, poNo={}, 明细={} 行, 总箱数={}, 总升数={}, 总金额={}, "
                        + "包干费={}, 中信保={}, 毛利率={}",
                LOG_BIZ, po.getId(), po.getPoNo(), items.size(), toPlain(finalTotalCartons), toPlain(finalTotalLiters),
                toPlain(finalTotalAmount), toPlain(finalPackageFee), toPlain(finalInsuranceFee),
                finalGrossMarginRate == null ? "未计算(成本价缺失)" : toPlain(finalGrossMarginRate));
        return List.of();
    }

    /**
     * 标记为人工复核
     *
     * <p>不通过原因同时写入 {@code fail_reason} 与 {@code remark}，备注已包含同一原因时不重复追加。
     * 测试模式（{@code advanceStatus=false}）仅回写原因，不改变状态、不发布阻断事件。</p>
     *
     * @param po            PO 主表
     * @param reasons       不通过原因
     * @param roundId       轮次标识
     * @param advanceStatus 是否推进状态
     */
    private void markManualReview(HeartPoDO po, List<String> reasons, String roundId, boolean advanceStatus) {
        String reason = truncate(String.join(HeartPoParseConstants.WARNING_SEPARATOR, reasons));
        HeartPoDO latest = heartPoMapper.selectById(po.getId());
        String remark = latest == null ? null : latest.getRemark();
        String mergedRemark;
        if (!StringUtils.hasText(remark)) {
            mergedRemark = reason;
        } else if (remark.contains(reason)) {
            mergedRemark = remark;
        } else {
            mergedRemark = truncate(remark + HeartPoParseConstants.WARNING_SEPARATOR + reason);
        }
        LambdaUpdateWrapper<HeartPoDO> update = Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, po.getId());
        if (advanceStatus) {
            update.eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PARSED)
                    .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.MANUAL_REVIEW);
        }
        heartPoMapper.update(null, update
                .set(HeartPoDO::getFailReason, reason)
                .set(HeartPoDO::getRemark, mergedRemark)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        log.info("【{}】PO 规则校验不通过, 转人工复核={}, poId={}, poNo={}, reason={}",
                LOG_BIZ, advanceStatus, po.getId(), po.getPoNo(), reason);
        if (advanceStatus) {
            applicationEventPublisher.publishEvent(new HeartPoBlockedEvent(roundId, po.getPoNo(), po.getCacPoNo(),
                    HeartPoProcessStatusConstants.MANUAL_REVIEW, reason, true));
        }
    }

    /**
     * 计算中信保：{@code (X - Z*F*0.45) * 0.315% * 0.65}
     *
     * <p>X 取 PO 总金额，Z*F 取明细金额合计（已校验与总金额一致），系数全部来自 {@code heart.rule}。</p>
     *
     * @param amount 总金额
     * @return 中信保金额（元，保留 2 位）
     */
    private BigDecimal calcInsuranceFee(BigDecimal amount) {
        HeartProperties.Rule rule = heartProperties.getRule();
        BigDecimal base = amount.subtract(amount.multiply(rule.getShipmentRate()));
        return base.multiply(rule.getInsuranceRate())
                .multiply(rule.getInsuranceDiscount())
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 按启运港 + 柜型取包干费
     *
     * <p>报价数据全部来自 {@code heart.rule.package-fee-quotes}，代码不限定港口；
     * 未命中时返回 null，由调用方将包干费留空并记录备注，不阻断流程。</p>
     *
     * @param portOfLoading 启运港原文
     * @param containerType PO 柜型原文
     * @return 单柜包干费；无法匹配时返回 null
     */
    private BigDecimal resolvePackageFee(String portOfLoading, String containerType) {
        if (!StringUtils.hasText(portOfLoading) || !StringUtils.hasText(containerType)) {
            return null;
        }
        String container = resolveContainerType(containerType);
        if (container == null) {
            return null;
        }
        List<HeartProperties.PackageFeeQuote> quotes = heartProperties.getRule().getPackageFeeQuotes();
        if (quotes == null || quotes.isEmpty()) {
            return null;
        }
        String port = portOfLoading.trim();
        for (HeartProperties.PackageFeeQuote quote : quotes) {
            if (quote == null || !StringUtils.hasText(quote.getPort()) || quote.getFee() == null) {
                continue;
            }
            if (quote.getPort().trim().equalsIgnoreCase(port)
                    && StringUtils.hasText(quote.getContainer())
                    && quote.getContainer().trim().equalsIgnoreCase(container)) {
                return quote.getFee();
            }
        }
        return null;
    }

    /**
     * 解析柜型
     *
     * @param containerType 柜型原文
     * @return 小柜 / 大柜；无法识别时返回 null
     */
    private String resolveContainerType(String containerType) {
        if (matchKeyword(containerType, HeartPoRuleConstants.CONTAINER_SMALL_KEYWORDS)) {
            return HeartPoRuleConstants.CONTAINER_SMALL;
        }
        if (matchKeyword(containerType, HeartPoRuleConstants.CONTAINER_LARGE_KEYWORDS)) {
            return HeartPoRuleConstants.CONTAINER_LARGE;
        }
        return null;
    }

    /**
     * 判断文本是否命中任一关键字（忽略大小写）
     *
     * @param value    待匹配文本
     * @param keywords 关键字列表
     * @return true 表示命中
     */
    private boolean matchKeyword(String value, List<String> keywords) {
        String upper = value.toUpperCase(Locale.ROOT);
        return keywords.stream().anyMatch(keyword -> upper.contains(keyword.toUpperCase(Locale.ROOT)));
    }

    /**
     * 规范化港口名称：仅去除首尾空白，不做任何改写
     *
     * @param value 港口原文
     * @return 原值去空白；为空时返回 null
     */
    private String normalizePort(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 生成 PO 备注：追加成本价缺失、包干费未匹配、单箱量缺失、目的国缺失提示，避免重复追加
     *
     * @param remark                    原备注
     * @param costMissing               是否缺失成本价
     * @param packageFeeMissing         是否未匹配包干费
     * @param unitsPerCartonMissing     是否缺失单箱量
     * @param destinationCountryMissing 是否缺失目的国
     * @return 新备注
     */
    private String buildRemark(String remark, boolean costMissing, boolean packageFeeMissing,
                               boolean unitsPerCartonMissing, boolean destinationCountryMissing) {
        String result = remark;
        if (costMissing) {
            result = appendRemark(result, HeartPoRuleConstants.REMARK_COST_MISSING);
        }
        if (packageFeeMissing) {
            result = appendRemark(result, HeartPoRuleConstants.REMARK_PACKAGE_FEE_MISSING);
        }
        if (unitsPerCartonMissing) {
            result = appendRemark(result, HeartPoRuleConstants.REMARK_UNITS_PER_CARTON_MISSING);
        }
        if (destinationCountryMissing) {
            result = appendRemark(result, HeartPoRuleConstants.REMARK_DESTINATION_COUNTRY_MISSING);
        }
        return result;
    }

    /**
     * 追加备注项（已存在则跳过）
     *
     * @param remark 原备注
     * @param note   追加内容
     * @return 新备注
     */
    private String appendRemark(String remark, String note) {
        if (remark != null && remark.contains(note)) {
            return remark;
        }
        return StringUtils.hasText(remark)
                ? remark + HeartPoParseConstants.WARNING_SEPARATOR + note : note;
    }

    /**
     * 获取金额比较容差
     *
     * @return 容差（元）
     */
    private BigDecimal amountTolerance() {
        BigDecimal tolerance = heartProperties.getRule().getAmountTolerance();
        return tolerance == null ? BigDecimal.ZERO : tolerance;
    }

    /**
     * 获取毛利率保留小数位
     *
     * @return 小数位
     */
    private int grossMarginScale() {
        Integer scale = heartProperties.getRule().getGrossMarginScale();
        return scale == null ? 4 : scale;
    }

    /**
     * 截断失败原因，避免超出列长度
     *
     * @param reason 原始原因
     * @return 截断后的原因
     */
    private String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= HeartPoParseConstants.REMARK_MAX_LENGTH
                ? reason : reason.substring(0, HeartPoParseConstants.REMARK_MAX_LENGTH);
    }

    /**
     * 数字转文本（去尾零，便于日志阅读）
     *
     * @param value 数字
     * @return 文本；null 返回空串
     */
    private String toPlain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }
}
