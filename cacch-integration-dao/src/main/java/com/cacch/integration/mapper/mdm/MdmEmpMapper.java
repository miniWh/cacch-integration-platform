package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpDeptLevelDO;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 人员主数据身份主档 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmEmpMapper extends BaseMapper<MdmEmpDO> {

    /**
     * 按人员编号查询本人及其各级部门（本人所在部门 → 根节点）
     *
     * <p>取数规则：最近一条任职（当前有效优先，无当前任职时回退最近历史任职）
     * → org_code 经 ods_ihr_dept 反查部门编码 → 部门编码去重 → 递归向上；
     * 部门主档缺失时用任职行 org_name 兜底；部门负责人姓名/编号经 mdm_emp_src_ref
     * 取人员主档，缺失时回退 ods_ihr_emp。</p>
     *
     * @param empNo 人员编号（非空）
     * @return 每级一行的部门层级结果，按 level_no 升序；人员不存在或任职记录为空时返回空列表
     */
    @Select("""
            WITH RECURSIVE
            emp AS (
                SELECT e.id, e.emp_no, e.emp_name
                FROM mdm_emp e
                WHERE e.is_deleted = 0
                  AND e.emp_no = #{empNo}
            ),
            cur_assign AS (
                -- 最近一条任职：当前有效任职优先，无当前任职时回退最近历史任职；
                -- org_code 为 iHR 部门 ID 时经 ods_ihr_dept 反查部门编码
                SELECT COALESCE(od.department_code, a.org_code) AS org_code,
                       a.org_name
                FROM mdm_emp_org_assign a
                LEFT JOIN LATERAL (
                    SELECT x.department_code
                    FROM ods_ihr_dept x
                    WHERE x.ihr_dept_id = a.org_code
                      AND x.is_deleted = 0
                      AND x.department_code IS NOT NULL
                      AND x.department_code <> ''
                    LIMIT 1
                ) od ON TRUE
                WHERE a.is_deleted = 0
                  AND a.emp_id IN (SELECT id FROM emp)
                ORDER BY (a.valid_to IS NULL) DESC, a.valid_from DESC NULLS LAST, a.id DESC
                LIMIT 1
            ),
            dept_uniq AS (
                -- dept_code 无唯一约束，按更新时间取最新一条去重
                SELECT DISTINCT ON (dept_code)
                       dept_code, dept_name, parent_dept_code, principal_staff_id
                FROM mdm_dept
                WHERE is_deleted = 0
                  AND dept_code IS NOT NULL
                  AND dept_code <> ''
                ORDER BY dept_code, updated_at DESC, id DESC
            ),
            dept_tree AS (
                -- 锚点：本人最近任职部门；部门主档缺失时用任职行编码/名称兜底
                SELECT COALESCE(d.dept_code, ca.org_code)               AS dept_code,
                       COALESCE(d.dept_name, ca.org_name, ca.org_code)  AS dept_name,
                       d.parent_dept_code,
                       d.principal_staff_id,
                       1 AS level_no,
                       ARRAY[COALESCE(d.dept_code, ca.org_code)::text]  AS path_codes
                FROM cur_assign ca
                LEFT JOIN dept_uniq d ON d.dept_code = ca.org_code
            
                UNION ALL
            
                -- 递归：逐级向上取上级部门
                SELECT p.dept_code,
                       p.dept_name,
                       p.parent_dept_code,
                       p.principal_staff_id,
                       t.level_no + 1,
                       t.path_codes || p.dept_code::text
                FROM dept_uniq p
                JOIN dept_tree t ON p.dept_code = t.parent_dept_code
                WHERE t.level_no < 20
                  AND NOT (p.dept_code::text = ANY(t.path_codes))
            ),
            leader AS (
                -- 负责人 staffId → 人员主档工号、姓名
                SELECT r.src_entity_id AS staff_id,
                       MIN(e2.emp_no)   AS leader_no,
                       MIN(e2.emp_name) AS leader_name
                FROM mdm_emp_src_ref r
                JOIN mdm_emp e2 ON e2.id = r.emp_id AND e2.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'STAFF'
                GROUP BY r.src_entity_id
            )
            SELECT e.emp_no                                                   AS emp_no,
                   e.emp_name                                                 AS emp_name,
                   t.level_no                                                 AS level_no,
                   t.dept_code                                                AS dept_code,
                   t.dept_name                                                AS dept_name,
                   t.principal_staff_id                                       AS principal_staff_id,
                   COALESCE(l.leader_no, o.ihr_staff_no)                       AS leader_no,
                   COALESCE(l.leader_name, o.ihr_staff_name)                   AS leader_name
            FROM emp e
            LEFT JOIN dept_tree t ON TRUE
            LEFT JOIN leader    l ON l.staff_id = t.principal_staff_id
            LEFT JOIN ods_ihr_emp o ON o.ihr_staff_id = t.principal_staff_id
                                   AND o.is_deleted = 0
            ORDER BY e.emp_no, t.level_no
            """)
    List<MdmEmpDeptLevelDO> selectDeptLevelsByEmpNo(@Param("empNo") String empNo);
}
