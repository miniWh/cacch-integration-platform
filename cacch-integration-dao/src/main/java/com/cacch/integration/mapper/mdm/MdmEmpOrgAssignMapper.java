package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpOrgAssignDO;
import org.apache.ibatis.annotations.Mapper;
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
     * 岗位：position_code（iHR 职位 uuid）→ mdm_position_src_ref.src_entity_id → position_id。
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
            pos_ref AS (
                SELECT DISTINCT ON (src_entity_id)
                       src_entity_id, position_id
                FROM mdm_position_src_ref
                WHERE is_deleted = 0
                  AND src_sys_code = 'IHR'
                  AND src_entity_type = 'POSITION'
                ORDER BY src_entity_id, updated_at DESC, id DESC
            )
            UPDATE mdm_emp_org_assign a
            SET dept_id = COALESCE(a.dept_id,
                                   (SELECT d.id FROM dept_uniq d WHERE d.dept_code = a.org_code)),
                position_id = COALESCE(a.position_id,
                                       (SELECT p.position_id FROM pos_ref p WHERE p.src_entity_id = a.position_code)),
                updated_at = NOW()
            WHERE a.is_deleted = 0
              AND ((a.dept_id IS NULL AND a.org_code IS NOT NULL AND a.org_code <> '')
                OR (a.position_id IS NULL AND a.position_code IS NOT NULL AND a.position_code <> ''))
            """)
    int backfillReferences();
}
