package com.cacch.integration.common.constant.heart;

import java.math.BigDecimal;
import java.util.List;

/**
 * Heart PO 规则校验业务参数常量
 *
 * <p>承载确定性校验所需的单轮批量、柜型识别关键字与比较容差。
 * 港口名称、包干费报价表、中信保与毛利率系数均属业务数据，统一放在 {@code heart.rule} 配置下，
 * 代码中不出现任何固定港口。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HeartPoRuleConstants {

    private HeartPoRuleConstants() {
    }

    /**
     * 单轮最多校验 PO 数
     */
    public static final int VALIDATE_MAX_PER_ROUND = 10;

    /**
     * 小柜标识
     */
    public static final String CONTAINER_SMALL = "小柜";

    /**
     * 大柜标识
     */
    public static final String CONTAINER_LARGE = "大柜";

    /**
     * 小柜关键字（任一命中即归为小柜）
     */
    public static final List<String> CONTAINER_SMALL_KEYWORDS = List.of("20", "小柜", "SMALL");

    /**
     * 大柜关键字（任一命中即归为大柜）
     */
    public static final List<String> CONTAINER_LARGE_KEYWORDS = List.of("40", "大柜", "LARGE");

    /**
     * 升数比较容差（浮点误差容忍）
     */
    public static final BigDecimal LITERS_TOLERANCE = new BigDecimal("0.001");

    /**
     * 成本价缺失时写入 PO 备注的提示
     */
    public static final String REMARK_COST_MISSING = "成本价缺失，毛利率未重算";

    /**
     * 包干费未匹配报价表时写入 PO 备注的提示
     */
    public static final String REMARK_PACKAGE_FEE_MISSING = "包干费未匹配报价表";

    /**
     * 单箱量缺失时写入 PO 备注的提示
     */
    public static final String REMARK_UNITS_PER_CARTON_MISSING = "单箱量缺失，箱升一致性未校验";

    /**
     * 目的国缺失时写入 PO 备注的提示
     */
    public static final String REMARK_DESTINATION_COUNTRY_MISSING = "目的国未识别，请人工补录";

    /**
     * 物料编码长度（13 位数字）
     */
    public static final int PRODUCT_CODE_LENGTH = 13;
}
