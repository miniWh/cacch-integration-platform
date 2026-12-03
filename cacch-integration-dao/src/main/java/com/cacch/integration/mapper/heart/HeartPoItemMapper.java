package com.cacch.integration.mapper.heart;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.heart.HeartPoItemDO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * Heart 客户 PO 明细行 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface HeartPoItemMapper extends BaseMapper<HeartPoItemDO> {

    /**
     * 物理删除指定明细行（忽略逻辑删除标记）
     *
     * <p>用于临时测试接口按行号覆盖明细后清理多余行。</p>
     *
     * @param ids 待删除的明细主键，不可为空
     * @return 实际删除行数
     */
    @Delete("<script>DELETE FROM t_integration_crm_heart_po_item WHERE id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    int physicalDeleteByIds(@Param("ids") List<Long> ids);
}
