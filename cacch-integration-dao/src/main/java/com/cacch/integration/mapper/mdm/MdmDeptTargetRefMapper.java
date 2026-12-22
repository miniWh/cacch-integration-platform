package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmDeptTargetRefDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 部门下游实体映射 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmDeptTargetRefMapper extends BaseMapper<MdmDeptTargetRefDO> {

    /**
     * 查询部门在指定下游系统的实体 ID
     *
     * @param deptId        部门主档 ID
     * @param targetSysCode 下游系统编码
     * @return 下游实体 ID；无有效映射返回 null
     */
    @Select("SELECT target_entity_id FROM mdm_dept_target_ref "
            + "WHERE dept_id = #{deptId} AND target_sys_code = #{targetSysCode} AND is_deleted = 0")
    String selectTargetId(@Param("deptId") Long deptId, @Param("targetSysCode") String targetSysCode);

    /**
     * 幂等写入映射：存在则更新下游实体 ID 并恢复为正常状态
     *
     * @param id             内部主键（雪花）
     * @param deptId         部门主档 ID
     * @param targetSysCode  下游系统编码
     * @param targetEntityId 下游实体 ID
     * @return 影响行数
     */
    @Insert("INSERT INTO mdm_dept_target_ref (id, dept_id, target_sys_code, target_entity_id, created_at, updated_at, is_deleted) "
            + "VALUES (#{id}, #{deptId}, #{targetSysCode}, #{targetEntityId}, NOW(), NOW(), 0) "
            + "ON CONFLICT (dept_id, target_sys_code) DO UPDATE "
            + "SET target_entity_id = EXCLUDED.target_entity_id, is_deleted = 0, updated_at = NOW()")
    int upsert(@Param("id") Long id,
               @Param("deptId") Long deptId,
               @Param("targetSysCode") String targetSysCode,
               @Param("targetEntityId") String targetEntityId);

    /**
     * 逻辑删除映射（下游实体已删除时调用）
     *
     * @param deptId        部门主档 ID
     * @param targetSysCode 下游系统编码
     */
    @Update("UPDATE mdm_dept_target_ref SET is_deleted = 1, updated_at = NOW() "
            + "WHERE dept_id = #{deptId} AND target_sys_code = #{targetSysCode} AND is_deleted = 0")
    void logicDelete(@Param("deptId") Long deptId, @Param("targetSysCode") String targetSysCode);

    /**
     * 通用重放：逻辑删除指定部门所有下游映射（让 handler 走 create 分支而非误走 update）
     *
     * @param deptId 部门主档 ID
     * @return 影响行数
     */
    @Update("UPDATE mdm_dept_target_ref SET is_deleted = 1, updated_at = NOW() "
            + "WHERE dept_id = #{deptId} AND is_deleted = 0")
    int logicDeleteAllByDeptId(@Param("deptId") Long deptId);
}
