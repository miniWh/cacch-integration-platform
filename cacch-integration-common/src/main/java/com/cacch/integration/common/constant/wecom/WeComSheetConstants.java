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
}
