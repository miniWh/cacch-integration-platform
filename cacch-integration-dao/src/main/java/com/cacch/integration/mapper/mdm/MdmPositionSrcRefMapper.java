package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmPositionSrcRefDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 岗位主数据多源映射表 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmPositionSrcRefMapper extends BaseMapper<MdmPositionSrcRefDO> {

    /**
     * 按业务键查询 src_ref
     *
     * @param srcSysCode    来源系统编码（如 IHR）
     * @param srcEntityType 源系统实体类型（如 POSITION）
     * @param srcEntityId   源系统实体 ID（如 iHR 职位 uuid）
     * @return src_ref 记录；不存在时返回 null
     */
    @Select("SELECT id, position_id, src_sys_code, src_entity_type, src_entity_id, created_at, updated_at, is_deleted "
            + "FROM mdm_position_src_ref "
            + "WHERE src_sys_code = #{srcSysCode} "
            + "  AND src_entity_type = #{srcEntityType} "
            + "  AND src_entity_id = #{srcEntityId} "
            + "  AND is_deleted = 0")
    MdmPositionSrcRefDO selectByBusinessKey(@Param("srcSysCode") String srcSysCode,
                                            @Param("srcEntityType") String srcEntityType,
                                            @Param("srcEntityId") String srcEntityId);

    /**
     * 按主档 id 批量反查 src_ref（主档 id 集合 → iHR 岗位 uuid）
     *
     * @param srcSysCode    来源系统编码（如 IHR）
     * @param srcEntityType 源系统实体类型（如 POSITION）
     * @param positionIds   主档 id 集合（非空，调用方保证）
     * @return 命中的 src_ref 列表；无数据时返回空列表（非 null）
     */
    @Select("<script>" +
            "SELECT id, position_id, src_sys_code, src_entity_type, src_entity_id, created_at, updated_at, is_deleted "
            + "FROM mdm_position_src_ref "
            + "WHERE src_sys_code = #{srcSysCode} "
            + "  AND src_entity_type = #{srcEntityType} "
            + "  AND is_deleted = 0 "
            + "  AND position_id IN "
            + "<foreach collection='positionIds' item='positionId' open='(' separator=',' close=')'>#{positionId}</foreach>"
            + "</script>")
    List<MdmPositionSrcRefDO> selectByPositionIds(@Param("srcSysCode") String srcSysCode,
                                                  @Param("srcEntityType") String srcEntityType,
                                                  @Param("positionIds") Collection<Long> positionIds);

    /**
     * 幂等插入
     *
     * @param id            内部主键
     * @param positionId    关联的 mdm_position.id
     * @param srcSysCode    来源系统编码
     * @param srcEntityType 源系统实体类型
     * @param srcEntityId   源系统实体 ID
     */
    @Insert("INSERT INTO mdm_position_src_ref (id, position_id, src_sys_code, src_entity_type, src_entity_id) "
            + "VALUES (#{id}, #{positionId}, #{srcSysCode}, #{srcEntityType}, #{srcEntityId}) "
            + "ON CONFLICT (src_sys_code, src_entity_type, src_entity_id) DO NOTHING")
    int insertIgnore(@Param("id") Long id,
                     @Param("positionId") Long positionId,
                     @Param("srcSysCode") String srcSysCode,
                     @Param("srcEntityType") String srcEntityType,
                     @Param("srcEntityId") String srcEntityId);
}
