package com.cacch.integration.common.constant.heart;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Heart 订单提交业务常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HeartOrderConstants {

    private HeartOrderConstants() {
    }

    /**
     * 提交状态：取号成功
     */
    public static final String SUBMIT_STATUS_SUCCESS = "SUCCESS";

    /**
     * 提交状态：无待取号 PO
     */
    public static final String SUBMIT_STATUS_NO_DATA = "NO_DATA";

    /**
     * 提交状态：本次处理失败
     */
    public static final String SUBMIT_STATUS_FAILED = "FAILED";

    /**
     * 提交状态：本次跳过（未到可处理状态或正由其他任务处理）
     */
    public static final String SUBMIT_STATUS_SKIPPED = "SKIPPED";

    /**
     * 提交状态：部分成功（批量处理时存在失败项）
     */
    public static final String SUBMIT_STATUS_PARTIAL = "PARTIAL";

    /**
     * 提交记录状态：处理中（调用 CRM 前预写，返回后更新为终态）
     */
    public static final String RECORD_STATUS_PROCESSING = "PROCESSING";

    /**
     * 提交记录状态：成功
     */
    public static final String RECORD_STATUS_SUCCESS = "SUCCESS";

    /**
     * 提交记录状态：失败
     */
    public static final String RECORD_STATUS_FAILED = "FAILED";

    /**
     * 建单认领超时时间（分钟）：CREATING 状态超过该时长视为进程异常中断，允许重新认领
     */
    public static final int CREATE_CLAIM_TIMEOUT_MINUTES = 10;

    /**
     * 在线表格子表标题：待建订单
     */
    public static final String SMART_SHEET_TITLE_PENDING_ORDER = "待建订单";

    /**
     * 在线表格子表标题：已建订单（建单成功数据自「待建订单」搬移至此，表头与「待建订单」一致）
     */
    public static final String SMART_SHEET_TITLE_CREATED_ORDER = "已建订单";

    /**
     * 在线表格子表标题：数据源（人工维护的配置项，含 USD汇率）
     */
    public static final String SMART_SHEET_TITLE_DATA_SOURCE = "数据源";

    /**
     * 「数据源」子表表头名：配置项描述
     */
    public static final String DATA_SOURCE_SHEET_COL_NAME = "数据源";

    /**
     * 「数据源」子表表头名：数据源值
     */
    public static final String DATA_SOURCE_SHEET_COL_VALUE = "数据源值";

    /**
     * 「数据源」子表配置项：USD汇率
     *
     * <p>数据源值须为文本类型单元格，企微接口不返回数值类型单元格的值。</p>
     */
    public static final String DATA_SOURCE_ITEM_USD_EXCHANGE_RATE = "USD汇率";

    /**
     * 「数据源」子表最少读取行数（含表头行）
     */
    public static final int DATA_SOURCE_MIN_READ_ROWS = 50;

    /**
     * 在线表格子表标题：CAC PO源（人工维护的 CAC PO 号池）
     */
    public static final String SMART_SHEET_TITLE_CAC_PO_SOURCE = "CAC PO源";

    /**
     * 「CAC PO源」子表表头名：CAC PO
     */
    public static final String CAC_PO_SOURCE_SHEET_COL_CAC_PO = "CAC PO";

    /**
     * 「CAC PO源」子表表头名：状态
     */
    public static final String CAC_PO_SOURCE_SHEET_COL_STATUS = "状态";

    /**
     * 「CAC PO源」子表状态：未使用
     */
    public static final String CAC_PO_SOURCE_STATUS_UNUSED = "未使用";

    /**
     * 「CAC PO源」子表状态：已使用
     */
    public static final String CAC_PO_SOURCE_STATUS_USED = "已使用";

    /**
     * 待建订单表格列名：PO
     */
    public static final String SHEET_COL_PO = "PO";

    /**
     * 待建订单表格列名：CAC PO（取自「CAC PO源」子表）
     */
    public static final String SHEET_COL_CAC_PO = "CAC PO";

    /**
     * 待建订单表格列名：大小柜
     */
    public static final String SHEET_COL_CONTAINER = "大小柜";

    /**
     * 待建订单表格列名：备注
     */
    public static final String SHEET_COL_REMARK = "备注";

    /**
     * 待建订单表格列名：单价
     */
    public static final String SHEET_COL_UNIT_PRICE = "单价";

    /**
     * 待建订单表格列名：不打托单价
     */
    public static final String SHEET_COL_UNIT_PRICE_NO_PALLET = "不打托单价";

    /**
     * 待建订单表格列名：体积
     */
    public static final String SHEET_COL_VOLUME = "体积";

    /**
     * 待建订单表格列名：启运港
     */
    public static final String SHEET_COL_PORT_OF_LOADING = "启运港";

    /**
     * 待建订单表格列名：打托方式
     */
    public static final String SHEET_COL_PACKING_TYPE = "打托方式";

    /**
     * 待建订单表格列名：ETD
     */
    public static final String SHEET_COL_ETD = "ETD";

    /**
     * 待建订单表格列名：L
     */
    public static final String SHEET_COL_LITERS = "L";

    /**
     * 待建订单表格列名：总价
     */
    public static final String SHEET_COL_AMOUNT = "总价";

    /**
     * 待建订单表格列名：规格
     */
    public static final String SHEET_COL_SPEC = "规格";

    /**
     * 待建订单表格列名：船公司
     */
    public static final String SHEET_COL_SHIPPING_LINE = "船公司";

    /**
     * 待建订单表格列名：箱数
     */
    public static final String SHEET_COL_CARTONS = "箱数";

    /**
     * 待建订单表格列名：目的港
     */
    public static final String SHEET_COL_PORT_OF_DISCHARGE = "目的港";

    /**
     * 待建订单表格列名：产品名称
     */
    public static final String SHEET_COL_PRODUCT_NAME = "产品名称";

    /**
     * 待建订单表格列名：单箱毛重（单箱重量，KG）
     */
    public static final String SHEET_COL_CARTON_GROSS_WEIGHT = "单箱毛重";

    /**
     * 待建订单表格列名：毛重（单箱毛重 × 箱数，向上取整，KG）
     */
    public static final String SHEET_COL_GROSS_WEIGHT = "毛重";

    /**
     * 待建订单表格列名：毛重+额外纸箱（毛重 + 单套空箱重量 × 空箱套数，四舍五入取整，KG）
     */
    public static final String SHEET_COL_GROSS_WEIGHT_WITH_CARTON = "毛重+额外纸箱";

    /**
     * 待建订单表格列名：密度（KG/L）
     */
    public static final String SHEET_COL_DENSITY = "密度";

    /**
     * 待建订单表格列名：净重（L 列升数 × 密度，四舍五入取整，KG）
     */
    public static final String SHEET_COL_NET_WEIGHT = "净重";

    /**
     * 待建订单表格列名：空箱套数
     */
    public static final String SHEET_COL_EMPTY_CARTONS = "空箱套数";

    /**
     * 空箱套数默认值：单件容量 < 20L 的产品每个规格 5 个
     */
    public static final int EMPTY_CARTON_DEFAULT = 5;

    /**
     * 空箱套数默认值：PO 仅有 1 条明细时 10 个
     */
    public static final int EMPTY_CARTON_SINGLE_ITEM_DEFAULT = 10;

    /**
     * 空箱套数大规格阈值（L）：单件容量 >= 该值时为 0（含桶装）
     */
    public static final BigDecimal EMPTY_CARTON_LARGE_SPEC_LITERS = new BigDecimal("20");

    /**
     * 待建订单表格列名：净重+纸箱（净重 + 单套空箱重量 × 空箱套数，四舍五入取整，KG）
     */
    public static final String SHEET_COL_NET_WEIGHT_WITH_CARTON = "净重+纸箱";

    /**
     * 待建订单表格列名：包干费
     */
    public static final String SHEET_COL_LUMP_SUM_FEE = "包干费";

    /**
     * 待建订单表格列名：中信保
     */
    public static final String SHEET_COL_SINOSURE = "中信保";

    /**
     * 待建订单表格列名：USD中信保（中信保 ÷ 除数的美元口径金额，提交 CRM 时作为信保费）
     */
    public static final String SHEET_COL_OTHER_FEE = "USD中信保";

    /**
     * 待建订单表格列名：费用总计
     */
    public static final String SHEET_COL_TOTAL_FEE = "费用总计";

    /**
     * 待建订单表格列名：成本计算
     */
    public static final String SHEET_COL_COST = "成本计算";

    /**
     * 待建订单表格列名：成本价
     */
    public static final String SHEET_COL_COST_PRICE = "成本价";

    /**
     * 待建订单表格列名：毛利
     */
    public static final String SHEET_COL_GROSS_PROFIT = "毛利";

    /**
     * 搬移「已建订单」时按 PO 生成汇总行的求和列（按表头列名匹配，表头不存在则跳过该列）
     */
    public static final List<String> SHEET_SUMMARY_COL_TITLES = List.of(
            SHEET_COL_CARTONS, SHEET_COL_LITERS, SHEET_COL_NET_WEIGHT, SHEET_COL_NET_WEIGHT_WITH_CARTON,
            SHEET_COL_VOLUME, SHEET_COL_GROSS_WEIGHT, SHEET_COL_EMPTY_CARTONS, SHEET_COL_GROSS_WEIGHT_WITH_CARTON,
            SHEET_COL_AMOUNT, SHEET_COL_COST_PRICE, SHEET_COL_LUMP_SUM_FEE, SHEET_COL_SINOSURE,
            SHEET_COL_OTHER_FEE, SHEET_COL_TOTAL_FEE, SHEET_COL_GROSS_PROFIT);

    /**
     * 汇总行按整数展示（四舍五入取整）的汇总列
     */
    public static final List<String> SHEET_SUMMARY_INTEGER_COL_TITLES = List.of(SHEET_COL_LUMP_SUM_FEE);

    /**
     * 待建订单表格列名：毛利率
     */
    public static final String SHEET_COL_GROSS_MARGIN_RATE = "毛利率";

    /**
     * 待建订单表格列名：结算单价
     */
    public static final String SHEET_COL_SETTLEMENT_UNIT_PRICE = "结算单价";

    /**
     * 待建订单表格列名：USD毛利
     */
    public static final String SHEET_COL_USD_GROSS_PROFIT = "USD毛利";

    /**
     * 待建订单表格列名：USD考核价
     */
    public static final String SHEET_COL_USD_ASSESSMENT_PRICE = "USD考核价";

    /**
     * 单套空箱重量（KG），由公式 3 ÷ 5 换算
     */
    public static final BigDecimal EMPTY_CARTON_WEIGHT_KG = new BigDecimal("0.6");

    /**
     * 待建订单表格列名：创建时间（写入时刻，yyyy-MM-dd HH:mm:ss）
     */
    public static final String SHEET_COL_CREATED_TIME = "创建时间";

    /**
     * 待建订单表格列名：订单状态（下拉单选）
     */
    public static final String SHEET_COL_ORDER_STATUS = "订单状态";

    /**
     * 待建订单表格列名：失败原因（建单失败的全部原因，每项以分号加换行结尾）
     */
    public static final String SHEET_COL_FAIL_REASON = "失败原因";

    /**
     * 待建订单表格列名：建单时间（建单成功时间，格式 {@link #ORDER_CREATED_TIME_PATTERN}）
     */
    public static final String SHEET_COL_ORDER_CREATED_TIME = "建单时间";

    /**
     * 建单时间写入在线表格的格式
     */
    public static final String ORDER_CREATED_TIME_PATTERN = "yyyy-MM-dd HH:mm";

    /**
     * 失败原因单项结尾符：全角分号加换行
     */
    public static final String FAIL_REASON_LINE_SUFFIX = "；\n";

    /**
     * 订单状态取值：待确认（写入待建订单时的默认状态）
     */
    public static final String ORDER_STATUS_PENDING_CONFIRM = "待确认";

    /**
     * 订单状态取值：建单失败（任一列未解析到值，或同一 PO 其他明细行存在失败原因时写入）
     */
    public static final String ORDER_STATUS_CREATE_FAILED = "建单失败";

    /**
     * 订单状态取值：已确认（人工确认后由订单提交接口处理）
     */
    public static final String ORDER_STATUS_CONFIRMED = "已确认";

    /**
     * 订单状态取值：建单处理（订单提交接口处理中）
     */
    public static final String ORDER_STATUS_PROCESSING = "建单处理";

    /**
     * 订单状态取值：已建单（建单成功）
     */
    public static final String ORDER_STATUS_CREATED = "已建单";

    /**
     * 打托方式取值：打托
     */
    public static final String PACKING_TYPE_PALLET = "打托";

    /**
     * 打托价差：打托方式的单价含该费用，不打托单价按单价扣减
     */
    public static final BigDecimal PALLET_UNIT_PRICE_DIFF = new BigDecimal("0.33");

    /**
     * 打托方式取值：不打托
     */
    public static final String PACKING_TYPE_NO_PALLET = "不打托";

    /**
     * 打托判断关键字：写入备注的值忽略大小写包含该关键字即视为打托
     */
    public static final String PACKING_PALLET_KEYWORD = "pallet";

    /**
     * 体积计算柜型系数：小柜
     */
    public static final BigDecimal VOLUME_COEFFICIENT_SMALL = BigDecimal.valueOf(25);

    /**
     * 体积计算柜型系数：大柜
     */
    public static final BigDecimal VOLUME_COEFFICIENT_LARGE = BigDecimal.valueOf(50);

    /**
     * 体积计算结果保留的小数位数，四舍五入
     */
    public static final int VOLUME_SCALE = 1;

    /**
     * 包干费港口关键字：上海（启运港文本忽略大小写包含任一关键字即命中）
     */
    public static final List<String> LUMP_SUM_PORT_SHANGHAI_KEYWORDS = List.of("上海", "SHANGHAI");

    /**
     * 包干费港口关键字：太仓（启运港文本忽略大小写包含任一关键字即命中）
     */
    public static final List<String> LUMP_SUM_PORT_TAICANG_KEYWORDS = List.of("太仓", "TAICANG");

    /**
     * 启运港标准名：上海
     */
    public static final String PORT_SHANGHAI = "上海";

    /**
     * 启运港标准名：太仓
     */
    public static final String PORT_TAICANG = "太仓";

    /**
     * 启运港归一化：按关键字包含匹配，统一中英文写法（表格写入、包干费校验、CRM 拆分共用）
     *
     * @param portOfLoading 启运港原文，如 Shanghai、SHANGHAI PORT、上海
     * @return 标准名「上海」或「太仓」；为空或无法识别时返回 {@code null}
     */
    public static String normalizePortOfLoading(String portOfLoading) {
        if (portOfLoading == null) {
            return null;
        }
        String upper = portOfLoading.trim().toUpperCase(Locale.ROOT);
        if (upper.isEmpty()) {
            return null;
        }
        if (LUMP_SUM_PORT_SHANGHAI_KEYWORDS.stream().anyMatch(upper::contains)) {
            return PORT_SHANGHAI;
        }
        if (LUMP_SUM_PORT_TAICANG_KEYWORDS.stream().anyMatch(upper::contains)) {
            return PORT_TAICANG;
        }
        return null;
    }

    /**
     * 判断两个启运港文本是否指向同一港口
     *
     * <p>双方均可归一化时按标准名比较（上海 / Shanghai 视为同一港口），
     * 任一方无法识别时退回忽略大小写的精确比较，保留 yml 扩展其他港口的能力。</p>
     *
     * @param left  启运港文本
     * @param right 启运港文本
     * @return true 表示同一港口
     */
    public static boolean isSamePort(String left, String right) {
        String leftPort = normalizePortOfLoading(left);
        String rightPort = normalizePortOfLoading(right);
        if (leftPort != null && rightPort != null) {
            return leftPort.equals(rightPort);
        }
        return left != null && right != null && left.trim().equalsIgnoreCase(right.trim());
    }

    /**
     * 包干费金额（汇总）：上海小柜，单票报关
     */
    public static final BigDecimal LUMP_SUM_FEE_SHANGHAI_SMALL = new BigDecimal("4900");

    /**
     * 包干费金额（汇总）：上海小柜，2 票报关
     */
    public static final BigDecimal LUMP_SUM_FEE_SHANGHAI_SMALL_TWO_DECLARATIONS = new BigDecimal("5000");

    /**
     * 包干费金额（汇总）：上海大柜，单票报关
     */
    public static final BigDecimal LUMP_SUM_FEE_SHANGHAI_LARGE = new BigDecimal("6800");

    /**
     * 包干费金额（汇总）：上海大柜，2 票报关
     */
    public static final BigDecimal LUMP_SUM_FEE_SHANGHAI_LARGE_TWO_DECLARATIONS = new BigDecimal("6900");

    /**
     * 包干费金额（汇总）：太仓小柜，单票与 2 票报关相同
     */
    public static final BigDecimal LUMP_SUM_FEE_TAICANG_SMALL = new BigDecimal("3900");

    /**
     * 包干费金额（汇总）：太仓大柜，单票与 2 票报关相同
     */
    public static final BigDecimal LUMP_SUM_FEE_TAICANG_LARGE = new BigDecimal("4700");

    /**
     * 中信保扣减系数：不打托单价 × L × 该系数后从总价中扣减
     */
    public static final BigDecimal SINOSURE_DEDUCTION_RATE = new BigDecimal("0.45");

    /**
     * 中信保费率：0.315%
     */
    public static final BigDecimal SINOSURE_PREMIUM_RATE = new BigDecimal("0.00315");

    /**
     * 中信保比例系数
     */
    public static final BigDecimal SINOSURE_RATIO = new BigDecimal("0.65");

    /**
     * USD中信保除数：中信保 ÷ 该值
     */
    public static final BigDecimal OTHER_FEE_DIVISOR = new BigDecimal("6.7");

    /**
     * 成本计算扣减比例：总价 × 该比例后从总价中扣减
     */
    public static final BigDecimal COST_DEDUCTION_RATE = new BigDecimal("0.0315");

    /**
     * 百分比换算系数：比值 × 该值换算为百分比
     */
    public static final BigDecimal PERCENT_COEFFICIENT = new BigDecimal("100");

    /**
     * 结算单价计算系数：单价先乘该系数（公式中的 1.09）
     */
    public static final BigDecimal SETTLEMENT_UNIT_PRICE_COEFFICIENT_ONE = new BigDecimal("1.09");

    /**
     * 结算单价计算系数：再乘该系数（公式中的 0.97）
     */
    public static final BigDecimal SETTLEMENT_UNIT_PRICE_COEFFICIENT_TWO = new BigDecimal("0.97");
}
