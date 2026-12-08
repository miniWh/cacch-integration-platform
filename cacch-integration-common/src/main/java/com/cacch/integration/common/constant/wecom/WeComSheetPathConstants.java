package com.cacch.integration.common.constant.wecom;

/**
 * 企业微信在线表格接口地址常量
 *
 * <p>传统在线表格（链接形如 /sheet/{docid}）使用 wedoc/spreadsheet/* 接口，
 * 与智能表格 wedoc/smartsheet/* 接口互不通用。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComSheetPathConstants {

    private WeComSheetPathConstants() {
    }

    /**
     * 在线表格 — 获取子表行列信息 API 地址
     */
    public static final String SHEET_PROPERTIES_URL = "https://qyapi.weixin.qq.com/cgi-bin/wedoc/spreadsheet/get_sheet_properties?access_token=%s";

    /**
     * 在线表格 — 获取区域数据 API 地址
     */
    public static final String SHEET_RANGE_DATA_URL = "https://qyapi.weixin.qq.com/cgi-bin/wedoc/spreadsheet/get_sheet_range_data?access_token=%s";

    /**
     * 在线表格 — 修改表格内容 API 地址
     */
    public static final String SHEET_BATCH_UPDATE_URL = "https://qyapi.weixin.qq.com/cgi-bin/wedoc/spreadsheet/batch_update?access_token=%s";
}
