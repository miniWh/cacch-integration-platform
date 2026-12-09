package com.cacch.integration.common.enums.heart;

import lombok.Getter;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;

import java.math.RoundingMode;
import java.util.Locale;

/**
 * Heart 客户产品固定数据枚举（品名、规格、单箱重量、密度）
 *
 * <p>AI 解析出的明细产品名称命中 {@link #productName} 时，规格、单箱重量（写入「单箱毛重」列）、
 * 密度（写入「密度」列）均以本枚举为准；未命中的 PO 整体阻塞，不写入在线表格。
 * 品名匹配规则：去除首尾空白、统一转大写后完全相等。数据不频繁变更，统一在此维护；
 * 与 {@link HeartProductSpecEnum}（规格 → CRM 物料编码对照）相互独立。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public enum HeartProductFixedDataEnum {

    /**
     * GA500
     */
    GA500("GA500", "500ML×20", "13.79", "1.18"),

    /**
     * GA1L
     */
    GA1L("GA1L", "1L×12", "16.19", "1.18"),

    /**
     * GA5L
     */
    GA5L("GA5L", "5L×4", "25.69", "1.18"),

    /**
     * GA20L
     */
    GA20L("GA20L", "20L×1", "25.2", "1.18"),

    /**
     * GA200D
     */
    GA200D("GA200D", "200D×1", "245.5", "1.18"),

    /**
     * GX500
     */
    GX500("GX500", "500ML×20", "13.59", "1.17"),

    /**
     * GX1L
     */
    GX1L("GX1L", "1L×12", "16", "1.17"),

    /**
     * GX5L
     */
    GX5L("GX5L", "5L×4", "25.36", "1.17"),

    /**
     * GX20L
     */
    GX20L("GX20L", "20L×1", "25.2", "1.17"),

    /**
     * HW500
     */
    HW500("HW500", "500ML×20", "13.48", "1.16"),

    /**
     * HW1L
     */
    HW1L("HW1L", "1L×12", "15.88", "1.16"),

    /**
     * HW5L
     */
    HW5L("HW5L", "5L×4", "25.16", "1.16"),

    /**
     * GT500
     */
    GT500("GT500", "500ML×20", "13.66", "1.198"),

    /**
     * GT1L
     */
    GT1L("GT1L", "1L×12", "16.28", "1.198"),

    /**
     * GT5L
     */
    GT5L("GT5L", "5L×4", "25.85", "1.198"),

    /**
     * HK500
     */
    HK500("HK500", "500ML×20", "13.48", "1.16"),

    /**
     * HK5L
     */
    HK5L("HK5L", "5L×4", "25.16", "1.16"),

    /**
     * NH500
     */
    NH500("NH500", "500ML×20", "13.82", "1.16"),

    /**
     * NH5L
     */
    NH5L("NH5L", "5L×4", "25.38", "1.16"),

    /**
     * AR
     */
    AR("AR", "5L×4", "25.44", "1.18"),

    /**
     * NPGA1L
     */
    NPGA1L("NPGA1L", "1L×12", "16.19", "1.18"),

    /**
     * NPGA500
     */
    NPGA500("NPGA500", "500ML×20", "13.79", "1.18"),

    /**
     * NPGA5L
     */
    NPGA5L("NPGA5L", "5L×4", "25.69", "1.18"),

    /**
     * HWB500
     */
    HWB500("HWB500", "500ML×20", "13.48", "1.16"),

    /**
     * HWB1L
     */
    HWB1L("HWB1L", "1L×12", "15.88", "1.16"),

    /**
     * HWB5L
     */
    HWB5L("HWB5L", "5L×4", "25.16", "1.16"),

    /**
     * MGA200D
     */
    MGA200D("MGA200D", "200D×1", "245.5", "1.18"),

    /**
     * MHWB20L
     */
    MHWB20L("MHWB20L", "20L×1", "24.8", "1.16");

    /**
     * 品名（与 AI 解析的产品名称比对，统一大写）
     */
    private final String productName;

    /**
     * 规格（如 500ML×20）
     */
    private final String spec;

    /**
     * 单箱重量（KG），写入「单箱毛重」列
     */
    private final String cartonWeight;

    /**
     * 密度（KG/L），写入「密度」列
     */
    private final String density;

    HeartProductFixedDataEnum(String productName, String spec, String cartonWeight, String density) {
        this.productName = productName;
        this.spec = spec;
        this.cartonWeight = cartonWeight;
        this.density = density;
    }

    /**
     * 解析规格中的单件容量（L）
     *
     * <p>规格格式为「容量×单箱数」，容量单位：ML 按千分之一升计，L 为升，D 为桶装（按升计）；
     * 如 500ML×20 → 0.5、1L×12 → 1、200D×1 → 200。</p>
     *
     * @return 单件容量（L）；规格为空或格式不符时返回 {@code null}
     */
    public BigDecimal unitLiters() {
        int separatorIndex = spec == null ? -1 : spec.indexOf('×');
        if (separatorIndex <= 0) {
            return null;
        }
        String capacity = spec.substring(0, separatorIndex).trim().toUpperCase(Locale.ROOT);
        BigDecimal divisor = BigDecimal.ONE;
        if (capacity.endsWith("ML")) {
            capacity = capacity.substring(0, capacity.length() - 2);
            divisor = BigDecimal.valueOf(1000);
        } else if (capacity.endsWith("L") || capacity.endsWith("D")) {
            capacity = capacity.substring(0, capacity.length() - 1);
        } else {
            return null;
        }
        try {
            return new BigDecimal(capacity.trim()).divide(divisor, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 按产品名称查找固定数据
     *
     * @param productName AI 解析出的产品名称，去除首尾空白并转大写后完全相等匹配
     * @return 命中项；产品名称为空或未命中时返回 {@code null}
     */
    public static HeartProductFixedDataEnum match(String productName) {
        if (!StringUtils.hasText(productName)) {
            return null;
        }
        String normalized = productName.trim().toUpperCase(Locale.ROOT);
        for (HeartProductFixedDataEnum item : values()) {
            if (item.productName.equals(normalized)) {
                return item;
            }
        }
        return null;
    }
}
