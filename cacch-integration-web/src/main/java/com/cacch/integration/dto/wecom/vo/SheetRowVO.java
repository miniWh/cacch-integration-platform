package com.cacch.integration.dto.wecom.vo;

import lombok.Data;

import java.util.List;

/**
 * 在线表格行数据 VO
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class SheetRowVO {

    private List<SheetCellVO> values;
}
