package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpOrgAssignDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 人员任职记录 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmEmpOrgAssignMapper extends BaseMapper<MdmEmpOrgAssignDO> {

    /**
     * 回填任职行的内部引用主键（轮末执行，仅补空值）
     *
     * <p>部门：org_code → mdm_dept.dept_code（按更新时间取最新一条）→ dept_id；
     * 岗位：position_code（职位业务编码）→ mdm_position.position_code（按更新时间取最新一条）→ position_id。
     * 已翻译成功的行不覆盖，返回实际回填行数。</p>
     *
     * @return 发生回填的行数
     */
    @Update("""
            WITH dept_uniq AS (
                SELECT DISTINCT ON (dept_code)
                       dept_code, id
                FROM mdm_dept
                WHERE is_deleted = 0
                  AND dept_code IS NOT NULL
                  AND dept_code <> ''
                ORDER BY dept_code, updated_at DESC, id DESC
            ),
            pos_uniq AS (
                SELECT DISTINCT ON (position_code)
                       position_code, id
                FROM mdm_position
                WHERE is_deleted = 0
                  AND position_code IS NOT NULL
                  AND position_code <> ''
                ORDER BY position_code, updated_at DESC, id DESC
            )
            UPDATE mdm_emp_org_assign a
            SET dept_id = COALESCE(a.dept_id,
                                   (SELECT d.id FROM dept_uniq d WHERE d.dept_code = a.org_code)),
                position_id = COALESCE(a.position_id,
                                       (SELECT p.id FROM pos_uniq p WHERE p.position_code = a.position_code)),
                updated_at = NOW()
            WHERE a.is_deleted = 0
              AND ((a.dept_id IS NULL AND a.org_code IS NOT NULL AND a.org_code <> '')
                OR (a.position_id IS NULL AND a.position_code IS NOT NULL AND a.position_code <> ''))
            """)
    int backfillReferences();

    /**
     * 查询人员当前有效的主任职记录
     *
     * <p>分发下游成员参数时只取主任职（{@code principal_flag = 'Y'} 且 {@code valid_to IS NULL}），
     * 一人多段任职时按生效起始日取最近一段。</p>
     *
     * @param empId 人员主档 ID
     * @return 当前主任职记录；无有效任职返回 null
     */
    @Select("SELECT * FROM mdm_emp_org_assign "
            + "WHERE emp_id = #{empId} AND principal_flag = 'Y' AND valid_to IS NULL AND is_deleted = 0 "
            + "ORDER BY valid_from DESC NULLS LAST, id DESC LIMIT 1")
    MdmEmpOrgAssignDO selectPrincipalActive(@Param("empId") Long empId);

    /**
     * 查询人员最近一段主任职记录（不限任职是否仍在有效期内）
     *
     * <p>用于离职补推场景：员工已离职时当前有效主任职为空，但仍需取到最后一段
     * 任职的部门用于下游参数，并据此判定应按删除处理。</p>
     *
     * @param empId 人员主档 ID
     * @return 最近一段主任职记录；从未有过主任职返回 null
     */
    @Select("SELECT * FROM mdm_emp_org_assign "
            + "WHERE emp_id = #{empId} AND principal_flag = 'Y' AND is_deleted = 0 "
            + "ORDER BY valid_from DESC NULLS LAST, id DESC LIMIT 1")
    MdmEmpOrgAssignDO selectPrincipalLatest(@Param("empId") Long empId);
}
