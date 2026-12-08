package com.cacch.integration.manager.wecom.api;

import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;

/**
 * 企业微信在线表格编排接口（对外唯一入口）
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComSheetManager {

    /**
     * 查询在线表格子表行列信息（使用配置中的自建应用 corpid + secret 鉴权）
     *
     * @param docId 在线表格 docid
     * @return 子表属性列表响应
     */
    WeComSheetPropertiesResponse getSheetProperties(String docId);

    /**
     * 查询在线表格区域数据（使用配置中的自建应用 corpid + secret 鉴权）
     *
     * @param docId   在线表格 docid
     * @param sheetId 子表 ID
     * @param range   查询范围，A1 表示法
     * @return 区域数据响应
     */
    WeComSheetRangeDataResponse getSheetRangeData(String docId, String sheetId, String range);
}
