package com.cacch.integration.dto.wecom.vo;

import lombok.Data;

import java.util.List;

/**
 * 在线表格区域数据 VO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class SheetGridDataVO {

    /**
     * 起始行编号，从 0 开始
     */
    private Integer startRow;

    /**
     * 起始列编号，从 0 开始
     */
    private Integer startColumn;

    private List<SheetRowVO> rows;
}
