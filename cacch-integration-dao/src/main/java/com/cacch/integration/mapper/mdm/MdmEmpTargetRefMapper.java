package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpTargetRefDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 人员下游实体映射 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmEmpTargetRefMapper extends BaseMapper<MdmEmpTargetRefDO> {

    /**
     * 查询人员在指定下游系统的实体 ID
     *
     * @param empId         人员主档 ID
     * @param targetSysCode 下游系统编码
     * @return 下游实体 ID；无有效映射返回 null
     */
    @Select("SELECT target_entity_id FROM mdm_emp_target_ref "
            + "WHERE emp_id = #{empId} AND target_sys_code = #{targetSysCode} AND is_deleted = 0")
    String selectTargetId(@Param("empId") Long empId, @Param("targetSysCode") String targetSysCode);

    /**
     * 幂等写入映射：存在则更新下游实体 ID 并恢复为正常状态
     *
     * @param id             内部主键（雪花）
     * @param empId          人员主档 ID
     * @param targetSysCode  下游系统编码
     * @param targetEntityId 下游实体 ID
     * @return 影响行数
     */
    @Insert("INSERT INTO mdm_emp_target_ref "
            + "(id, emp_id, target_sys_code, target_entity_id, created_at, updated_at, is_deleted) "
            + "VALUES (#{id}, #{empId}, #{targetSysCode}, #{targetEntityId}, NOW(), NOW(), 0) "
            + "ON CONFLICT (emp_id, target_sys_code) DO UPDATE "
            + "SET target_entity_id = EXCLUDED.target_entity_id, is_deleted = 0, updated_at = NOW()")
    int upsert(@Param("id") Long id,
               @Param("empId") Long empId,
               @Param("targetSysCode") String targetSysCode,
               @Param("targetEntityId") String targetEntityId);
}
