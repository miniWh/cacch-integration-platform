package com.cacch.integration.common.constant.wecom;

/**
 * 企业微信在线表格接口限制常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComSheetConstants {

    private WeComSheetConstants() {
    }

    /**
     * 修改表格内容单次请求行数上限
     */
    public static final int UPDATE_MAX_ROWS = 1000;

    /**
     * 修改表格内容单次请求列数上限
     */
    public static final int UPDATE_MAX_COLUMNS = 200;

    /**
     * 修改表格内容单次请求单元格总数上限
     */
    public static final int UPDATE_MAX_CELLS = 10000;

    /**
     * 修改表格内容单次请求操作数上限（一次批量更新最多包含的操作个数）
     */
    public static final int BATCH_UPDATE_MAX_REQUESTS = 5;

    /**
     * 删除行列请求的维度取值：按行操作（企微枚举为单数 ROW，实测复数 ROWS 会返回 2400001）
     */
    public static final String DIMENSION_ROWS = "ROW";

    /**
     * 写入单元格默认字体
     */
    public static final String DEFAULT_FONT = "宋体";

    /**
     * 写入单元格默认字号
     */
    public static final int DEFAULT_FONT_SIZE = 10;
}
