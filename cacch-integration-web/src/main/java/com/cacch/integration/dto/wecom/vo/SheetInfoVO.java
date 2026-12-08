package com.cacch.integration.dto.wecom.vo;

import lombok.Data;

/**
 * 在线表格子表属性 VO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class SheetInfoVO {

    private String sheetId;

    private String title;

    /**
     * 表格总行数
     */
    private Integer rowCount;

    /**
     * 表格总列数
     */
    private Integer columnCount;
}
