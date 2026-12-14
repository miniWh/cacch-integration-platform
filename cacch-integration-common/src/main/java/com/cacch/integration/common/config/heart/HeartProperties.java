package com.cacch.integration.common.config.heart;

import com.cacch.integration.common.constant.heart.HeartAiConstants;
import com.cacch.integration.common.constant.heart.HeartMailConstants;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Heart 订单自动化配置属性
 *
 * <p>配置 POJO 定义在 common 模块，由 web 模块通过 {@code @EnableConfigurationProperties} 注册为 Bean。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@ConfigurationProperties(prefix = "heart")
public class HeartProperties {

    /**
     * 建单相关 CRM 固定参数
     */
    private Crm crm = new Crm();

    /**
     * 企微智能表格参数（后续 Heart PO 入库数据同步写入）
     */
    private SmartSheet smartSheet = new SmartSheet();

    /**
     * 邮箱拉取参数
     */
    private Mail mail = new Mail();

    /**
     * PO 智能解析参数
     */
    private Ai ai = new Ai();

    /**
     * PO 规则校验参数
     */
    private Rule rule = new Rule();

    /**
     * 企微智能表格参数
     *
     * <p>用于后续将 Heart PO 入库数据同步写入指定在线表格。</p>
     */
    @Data
    public static class SmartSheet {

        /**
         * 智能文档 ID
         */
        private String docId = "";

        /**
         * 智能文档访问地址（不带反引号）
         */
        private String docUrl = "";
    }

    /**
     * Heart 建单 CRM 固定参数
     */
    @Data
    public static class Crm {

        /**
         * 合同客户编码
         */
        private String customerCode = "S1212000018";

        /**
         * 合同负责人 ID
         */
        private String ownerId = "6291185993388435139";

        /**
         * 工作流触发员工 ID
         */
        private String triggerEmployee = "6288291750959183118";

        /**
         * 建单后是否触发工作流
         */
        private Boolean isTrigger = Boolean.TRUE;
    }

    /**
     * 邮箱拉取参数（IMAP）
     */
    @Data
    public static class Mail {

        /**
         * IMAP 服务器地址
         */
        private String host = "imap.exmail.qq.com";

        /**
         * IMAP 端口
         */
        private Integer port = 993;

        /**
         * 是否启用 SSL
         */
        private Boolean ssl = Boolean.TRUE;

        /**
         * 邮箱账号
         */
        private String username;

        /**
         * 客户端专用密码/授权码
         */
        private String password;

        /**
         * 邮件文件夹
         */
        private String folder = HeartMailConstants.DEFAULT_FOLDER;

        /**
         * 单批处理邮件数（单轮会持续分批直到时间窗拉完）
         */
        private Integer batchSize = HeartMailConstants.DEFAULT_MAX_PER_ROUND;

        /**
         * 单轮最多处理邮件数
         *
         * @deprecated 语义已由 {@link #batchSize} 取代，仅保留兼容旧配置
         */
        @Deprecated
        private Integer maxPerRound;
    }

    /**
     * PO 智能解析参数（OpenAI 兼容接口）
     */
    @Data
    public static class Ai {

        /**
         * 是否启用 AI 解析（关闭时直接走 PDF 文本兜底）
         */
        private Boolean enabled = Boolean.TRUE;

        /**
         * 模型服务地址
         */
        private String baseUrl;

        /**
         * API 密钥（环境变量注入，禁止硬编码与打印）
         */
        private String apiKey;

        /**
         * 模型名称
         */
        private String model;

        /**
         * 提示词版本
         */
        private String promptVersion = HeartAiConstants.PROMPT_VERSION;

        /**
         * 采样温度，固定 0 保证稳定输出
         */
        private Double temperature = 0D;

        /**
         * 单次调用超时毫秒数
         */
        private Integer timeoutMs = HeartAiConstants.DEFAULT_TIMEOUT_MS;

        /**
         * 失败重试次数
         */
        private Integer retryTimes = HeartAiConstants.DEFAULT_RETRY_TIMES;

        /**
         * 自动通过置信度阈值
         */
        private BigDecimal confidenceThreshold = HeartAiConstants.CONFIDENCE_THRESHOLD;

        /**
         * 降级置信度阈值（低于该值转文本兜底）
         */
        private BigDecimal fallbackThreshold = HeartAiConstants.FALLBACK_THRESHOLD;

        /**
         * 送入模型的最大文本字符数
         */
        private Integer maxTextChars = HeartAiConstants.DEFAULT_MAX_TEXT_CHARS;

        /**
         * PDF 渲染 DPI（扫描件走图片通道）
         */
        private Integer renderDpi = HeartAiConstants.DEFAULT_RENDER_DPI;

        /**
         * 单次最多渲染页数
         */
        private Integer maxPages = HeartAiConstants.DEFAULT_MAX_PAGES;
    }

    /**
     * PO 规则校验参数
     */
    @Data
    public static class Rule {

        /**
         * 行金额 / 总金额比较容差（元）
         */
        private BigDecimal amountTolerance = new BigDecimal("0.05");

        /**
         * 出运比例（中信保公式中的 Z*F*0.45 系数）
         */
        private BigDecimal shipmentRate = new BigDecimal("0.45");

        /**
         * 中信保费率（0.315%）
         */
        private BigDecimal insuranceRate = new BigDecimal("0.00315");

        /**
         * 中信保折减系数
         */
        private BigDecimal insuranceDiscount = new BigDecimal("0.65");

        /**
         * 毛利率保留小数位
         */
        private Integer grossMarginScale = 4;

        /**
         * 包干费报价表：按启运港名称 + 柜型配置，任意港口均可扩展
         */
        private List<PackageFeeQuote> packageFeeQuotes = new ArrayList<>();

        /**
         * 包干费拆分报价表：提交 CRM 新增合同时按启运港 + 柜型 + 报关票数拆分为 AIT / JYX
         */
        private List<FeeSplitQuote> feeSplitQuotes = new ArrayList<>();
    }

    /**
     * 包干费拆分报价条目
     */
    @Data
    public static class FeeSplitQuote {

        /**
         * 启运港名称（与 PO 解析值精确匹配，忽略大小写）
         */
        private String port;

        /**
         * 柜型（小柜 / 大柜）
         */
        private String container;

        /**
         * 报关票数：PO 内不同产品名称数量为 1 时取 1，大于等于 2 时取 2
         */
        private Integer declarations;

        /**
         * 包干费中 AIT 承担金额（元）
         */
        private BigDecimal ait;

        /**
         * 订舱费中 JYX 承担金额（元）
         */
        private BigDecimal jyx;
    }

    /**
     * 包干费报价条目
     */
    @Data
    public static class PackageFeeQuote {

        /**
         * 启运港名称（与 PO 解析值精确匹配，忽略大小写）
         */
        private String port;

        /**
         * 柜型（小柜 / 大柜）
         */
        private String container;

        /**
         * 报关票数（1 或 2），为空视为通配，匹配任意票数
         */
        private Integer declarations;

        /**
         * 单柜包干费（元）
         */
        private BigDecimal fee;
    }
}
