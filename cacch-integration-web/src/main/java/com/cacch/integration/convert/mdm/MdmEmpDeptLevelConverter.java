package com.cacch.integration.convert.mdm;

import com.cacch.integration.dto.mdm.vo.MdmEmpDeptLevelVO;
import com.cacch.integration.entity.mdm.MdmEmpDeptLevelDO;
import org.mapstruct.Mapper;

import java.util.List;

/**
 * 人员部门层级 MapStruct 转换器
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper(componentModel = "spring")
public interface MdmEmpDeptLevelConverter {

    /**
     * 查询结果 DO → web 视图
     *
     * @param source 查询结果列表
     * @return web 视图列表
     */
    List<MdmEmpDeptLevelVO> toVOList(List<MdmEmpDeptLevelDO> source);
}
