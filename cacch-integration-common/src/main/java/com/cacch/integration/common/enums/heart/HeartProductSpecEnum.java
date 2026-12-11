package com.cacch.integration.common.enums.heart;

import lombok.Getter;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * Heart 产品名称与 CRM 物料编码对照
 *
 * <p>产品名称取自在线表格明细的产品名称字段（如 {@code GA500}），物料编码为勤策商品编码，
 * 是订单落库时 {@code pd_code} 的唯一本地来源。新增产品时在此追加枚举项；
 * 名称未命中时不编造编码，留空并记日志，由建单阶段转人工处理。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public enum HeartProductSpecEnum {

    /**
     * GA500
     */
    GA500("GA500", "5104020060002"),

    /**
     * GA1L
     */
    GA1L("GA1L", "5104020060011"),

    /**
     * GA5L
     */
    GA5L("GA5L", "5104020060012"),

    /**
     * GA20L
     */
    GA20L("GA20L", "5104020060003"),

    /**
     * GA200D
     */
    GA200D("GA200D", "5104020060004"),

    /**
     * MGA200D
     */
    MGA200D("MGA200D", "5104020060061"),

    /**
     * GX500
     */
    GX500("GX500", "5104020060029"),

    /**
     * GX1L
     */
    GX1L("GX1L", "5104020060032"),

    /**
     * GX5L
     */
    GX5L("GX5L", "5104020060028"),

    /**
     * GX20L
     */
    GX20L("GX20L", "5104020060030"),

    /**
     * GX200D
     */
    GX200D("GX200D", "5104020060031"),

    /**
     * NPGA500
     */
    NPGA500("NPGA500", "5104020060024"),

    /**
     * NPGA1L
     */
    NPGA1L("NPGA1L", "5104020060027"),

    /**
     * NPGA5L
     */
    NPGA5L("NPGA5L", "5104020060023"),

    /**
     * NPGA20L
     */
    NPGA20L("NPGA20L", "5104020060025"),

    /**
     * NPGA200D
     */
    NPGA200D("NPGA200D", "5104020060026"),

    /**
     * HWB500
     */
    HWB500("HWB500", "5104020130006"),

    /**
     * HWB1L
     */
    HWB1L("HWB1L", "5104020130005"),

    /**
     * HWB5L
     */
    HWB5L("HWB5L", "5104020130007"),

    /**
     * MHWB20L
     */
    MHWB20L("MHWB20L", "5104020130013");

    /**
     * 规格
     */
    private final String spec;

    /**
     * CRM 物料编码
     */
    private final String pdCode;

    HeartProductSpecEnum(String spec, String pdCode) {
        this.spec = spec;
        this.pdCode = pdCode;
    }

    /**
     * 按规格查找对照项
     *
     * @param spec 规格原文，去除首尾空白后忽略大小写匹配
     * @return 命中项；规格为空或未命中时返回 null
     */
    public static HeartProductSpecEnum of(String spec) {
        if (!StringUtils.hasText(spec)) {
            return null;
        }
        String normalized = spec.trim().toUpperCase(Locale.ROOT);
        for (HeartProductSpecEnum item : values()) {
            if (item.spec.equals(normalized)) {
                return item;
            }
        }
        return null;
    }
}
