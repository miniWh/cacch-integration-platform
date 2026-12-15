package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmJobTitleSrcRefDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 职务主数据多源映射表 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmJobTitleSrcRefMapper extends BaseMapper<MdmJobTitleSrcRefDO> {

    /**
     * 按业务键单条反查 src_ref（iHR 职务 uuid → 主档 id）
     *
     * @param srcSysCode    来源系统编码（如 IHR）
     * @param srcEntityType 源系统实体类型（如 JOB_TITLE）
     * @param srcEntityId   源系统实体 ID（如 iHR 职务 uuid）
     * @return src_ref 记录；不存在时返回 null
     */
    @Select("SELECT id, job_title_id, src_sys_code, src_entity_type, src_entity_id, created_at, updated_at, is_deleted "
            + "FROM mdm_job_title_src_ref "
            + "WHERE src_sys_code = #{srcSysCode} "
            + "  AND src_entity_type = #{srcEntityType} "
            + "  AND src_entity_id = #{srcEntityId} "
            + "  AND is_deleted = 0")
    MdmJobTitleSrcRefDO selectByBusinessKey(@Param("srcSysCode") String srcSysCode,
                                            @Param("srcEntityType") String srcEntityType,
                                            @Param("srcEntityId") String srcEntityId);

    /**
     * 按主档 id 批量反查 src_ref（主档 id 集合 → iHR 职务 uuid）
     *
     * @param srcSysCode    来源系统编码（如 IHR）
     * @param srcEntityType 源系统实体类型（如 JOB_TITLE）
     * @param jobTitleIds   主档 id 集合（非空，调用方保证）
     * @return 命中的 src_ref 列表；无数据时返回空列表（非 null）
     */
    @Select("<script>" +
            "SELECT id, job_title_id, src_sys_code, src_entity_type, src_entity_id, created_at, updated_at, is_deleted "
            + "FROM mdm_job_title_src_ref "
            + "WHERE src_sys_code = #{srcSysCode} "
            + "  AND src_entity_type = #{srcEntityType} "
            + "  AND is_deleted = 0 "
            + "  AND job_title_id IN "
            + "<foreach collection='jobTitleIds' item='jobTitleId' open='(' separator=',' close=')'>#{jobTitleId}</foreach>"
            + "</script>")
    List<MdmJobTitleSrcRefDO> selectByJobTitleIds(@Param("srcSysCode") String srcSysCode,
                                                  @Param("srcEntityType") String srcEntityType,
                                                  @Param("jobTitleIds") Collection<Long> jobTitleIds);

    /**
     * 幂等插入
     *
     * @param id            内部主键
     * @param jobTitleId    关联的 mdm_job_title.id
     * @param srcSysCode    来源系统编码
     * @param srcEntityType 源系统实体类型
     * @param srcEntityId   源系统实体 ID
     * @return 受影响行数（冲突时 0）
     */
    @Insert("INSERT INTO mdm_job_title_src_ref (id, job_title_id, src_sys_code, src_entity_type, src_entity_id) "
            + "VALUES (#{id}, #{jobTitleId}, #{srcSysCode}, #{srcEntityType}, #{srcEntityId}) "
            + "ON CONFLICT (src_sys_code, src_entity_type, src_entity_id) DO NOTHING")
    int insertIgnore(@Param("id") Long id,
                     @Param("jobTitleId") Long jobTitleId,
                     @Param("srcSysCode") String srcSysCode,
                     @Param("srcEntityType") String srcEntityType,
                     @Param("srcEntityId") String srcEntityId);
}
