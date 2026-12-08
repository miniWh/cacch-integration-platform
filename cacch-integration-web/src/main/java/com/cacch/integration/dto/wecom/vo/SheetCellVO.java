package com.cacch.integration.dto.wecom.vo;

import lombok.Data;

/**
 * 在线表格单元格取值 VO（文本与超链接二选一，不含样式）
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class SheetCellVO {

    /**
     * 文本内容
     */
    private String text;

    /**
     * 超链接标题
     */
    private String linkText;

    /**
     * 超链接地址
     */
    private String linkUrl;
}
