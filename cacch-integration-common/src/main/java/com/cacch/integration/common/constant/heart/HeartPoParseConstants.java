package com.cacch.integration.common.constant.heart;

import java.util.List;

/**
 * Heart 邮件 PO 解析业务参数常量
 *
 * <p>承载「邮件 PDF → AI 解析 → PO 主表/明细表」链路的单轮批量、附件识别、
 * 数据来源、日期格式、日志域与备注长度等可复用参数，避免魔法值散落。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HeartPoParseConstants {

    private HeartPoParseConstants() {
    }

    /**
     * 单轮最多解析邮件数
     */
    public static final int PARSE_MAX_PER_ROUND = 10;

    /**
     * PDF 附件扩展名（小写）
     */
    public static final String PDF_EXTENSION = ".pdf";

    /**
     * 明细数据来源：AI 解析
     */
    public static final String DATA_SOURCE_AI = "AI";

    /**
     * ETD 原文日期解析格式（依次尝试）
     */
    public static final List<String> DATE_PATTERNS = List.of("yyyy-MM-dd", "yyyy/MM/dd", "yyyy.MM.dd");

    /**
     * 日志业务标识
     */
    public static final String LOG_BIZ = "HeartPO解析业务";

    /**
     * 备注 / 失败原因最大长度
     */
    public static final int REMARK_MAX_LENGTH = 1000;

    /**
     * 邮件无 PDF 附件时的失败原因
     */
    public static final String NO_PDF_REASON = "无 PDF 附件";

    /**
     * 解析告警备注前缀
     */
    public static final String REMARK_WARNING_PREFIX = "解析告警: ";

    /**
     * 解析告警分隔符
     */
    public static final String WARNING_SEPARATOR = "；";

    /**
     * 附件元信息字段：文件名
     */
    public static final String ATTACHMENT_NAME = "name";

    /**
     * 附件元信息字段：可访问 URL
     */
    public static final String ATTACHMENT_PATH = "path";

    /**
     * 临时测试接口使用的样本 PDF 固定路径（服务器已上传）
     */
    public static final String TEST_SAMPLE_PATH = "D:\\Software\\IdeaProject\\cacch-integration-platform\\docs\\requirements\\heart\\samples\\PO(DO) 2027 051-1 CAC.pdf";
}
