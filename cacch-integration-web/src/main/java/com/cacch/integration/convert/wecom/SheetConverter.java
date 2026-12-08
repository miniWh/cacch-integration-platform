package com.cacch.integration.convert.wecom;

import com.cacch.integration.dto.wecom.vo.SheetCellVO;
import com.cacch.integration.dto.wecom.vo.SheetGridDataVO;
import com.cacch.integration.dto.wecom.vo.SheetInfoVO;
import com.cacch.integration.dto.wecom.vo.SheetRowVO;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetPropertiesResponse;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetProperty;
import com.cacch.integration.integration.wecom.client.dto.sheet.WeComSheetRangeDataResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * 企微在线表格 MapStruct 转换器
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper(componentModel = "spring")
public interface SheetConverter {

    SheetInfoVO toInfoVO(WeComSheetProperty property);

    List<SheetInfoVO> toInfoVOList(List<WeComSheetProperty> properties);

    default List<SheetInfoVO> toInfoVOList(WeComSheetPropertiesResponse response) {
        if (response == null || response.getProperties() == null) {
            return List.of();
        }
        return toInfoVOList(response.getProperties());
    }

    @Mapping(source = "startRow", target = "startRow")
    @Mapping(source = "startColumn", target = "startColumn")
    SheetGridDataVO toGridDataVO(WeComSheetRangeDataResponse.WeComGridData grid);

    List<SheetRowVO> toRowVOList(List<WeComSheetRangeDataResponse.WeComRowData> rows);

    @Mapping(source = "cellValue.text", target = "text")
    @Mapping(source = "cellValue.link.text", target = "linkText")
    @Mapping(source = "cellValue.link.url", target = "linkUrl")
    SheetCellVO toCellVO(WeComSheetRangeDataResponse.WeComCellData cell);

    List<SheetCellVO> toCellVOList(List<WeComSheetRangeDataResponse.WeComCellData> cells);

    default SheetGridDataVO toGridDataVO(WeComSheetRangeDataResponse response) {
        if (response == null || response.getData() == null) {
            return null;
        }
        return toGridDataVO(response.getData().getResult());
    }
}
