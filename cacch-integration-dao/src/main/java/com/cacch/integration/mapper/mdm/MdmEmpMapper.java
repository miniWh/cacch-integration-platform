package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpDeptLevelDO;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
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
                       id, dept_code, dept_name, parent_dept_id, principal_emp_id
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
                       d.parent_dept_id,
                       d.principal_emp_id,
                       1 AS level_no,
                       ARRAY[COALESCE(d.dept_code, ca.org_code)::text]  AS path_codes
                FROM cur_assign ca
                LEFT JOIN dept_uniq d ON d.dept_code = ca.org_code
            
                UNION ALL
            
                -- 递归：逐级向上取上级部门（父子关系走主数据侧 mdm_dept.parent_dept_id）
                SELECT p.dept_code,
                       p.dept_name,
                       p.parent_dept_id,
                       p.principal_emp_id,
                       t.level_no + 1,
                       t.path_codes || p.dept_code::text
                FROM dept_uniq p
                JOIN dept_tree t ON p.id = t.parent_dept_id
                WHERE t.level_no < 20
                  AND NOT (p.dept_code::text = ANY(t.path_codes))
            ),
            leader AS (
                -- 负责人（mdm_emp.id）→ 人员主档工号、姓名；src_ref 提供 iHR staffId 用于 ods 兜底
                SELECT r.emp_id,
                       MIN(r.src_entity_id) AS staff_id,
                       MIN(e2.emp_no)       AS leader_no,
                       MIN(e2.emp_name)     AS leader_name
                FROM mdm_emp_src_ref r
                JOIN mdm_emp e2 ON e2.id = r.emp_id AND e2.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'STAFF'
                GROUP BY r.emp_id
            )
            SELECT e.emp_no                                                   AS emp_no,
                   e.emp_name                                                 AS emp_name,
                   t.level_no                                                 AS level_no,
                   t.dept_code                                                AS dept_code,
                   t.dept_name                                                AS dept_name,
                   t.principal_emp_id                                         AS principal_emp_id,
                   COALESCE(l.leader_no, o.ihr_staff_no)                       AS leader_no,
                   COALESCE(l.leader_name, o.ihr_staff_name)                   AS leader_name
            FROM emp e
            LEFT JOIN dept_tree t ON TRUE
            LEFT JOIN leader    l ON l.emp_id = t.principal_emp_id
            LEFT JOIN ods_ihr_emp o ON o.ihr_staff_id = l.staff_id
                                   AND o.is_deleted = 0
            ORDER BY e.emp_no, t.level_no
            """)
    List<MdmEmpDeptLevelDO> selectDeptLevelsByEmpNo(@Param("empNo") String empNo);

    /**
     * 全量复算人员数据质量标识（轮末执行，按落库同一口径重算 dq_flag / dq_reason）
     *
     * <p>取数规则：mdm_emp → mdm_emp_src_ref（IHR/STAFF）→ ods_ihr_emp 最新快照；
     * 引用翻译结果取最近一条任职（当前有效优先）的 dept_id / position_id。
     * 仅更新 dq_flag 或 dq_reason 发生变化的行，返回受影响行数。</p>
     *
     * @return 质量标识发生变化的行数
     */
    @Update("""
            WITH latest_assign AS (
                SELECT DISTINCT ON (a.emp_id)
                       a.emp_id, a.dept_id, a.position_id
                FROM mdm_emp_org_assign a
                WHERE a.is_deleted = 0
                ORDER BY a.emp_id, (a.valid_to IS NULL) DESC, a.valid_from DESC NULLS LAST, a.id DESC
            ),
            staff_ods AS (
                SELECT DISTINCT ON (r.emp_id)
                       r.emp_id,
                       o.ihr_staff_id, o.ihr_staff_no, o.ihr_staff_name, o.ihr_id_card,
                       o.ihr_status, o.ihr_hire_date, o.ihr_dept_id, o.ihr_position_id
                FROM mdm_emp_src_ref r
                LEFT JOIN ods_ihr_emp o ON o.ihr_staff_id = r.src_entity_id AND o.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'STAFF'
                ORDER BY r.emp_id, o.updated_at DESC NULLS LAST
            ),
            judged AS (
                SELECT e.id,
                       CONCAT_WS('；',
                           CASE WHEN btrim(COALESCE(s.ihr_staff_no, e.emp_no, '')) = ''
                                THEN '工号为空' END,
                           CASE WHEN btrim(COALESCE(s.ihr_staff_name, e.emp_name, '')) = ''
                                THEN '姓名为空' END,
                           CASE WHEN btrim(COALESCE(s.ihr_id_card, e.id_card, '')) = ''
                                THEN '证件号缺失' END,
                           CASE WHEN s.emp_id IS NULL OR s.ihr_staff_id IS NULL
                                THEN '源数据缺失' END,
                           CASE WHEN s.ihr_status IS NOT NULL
                                 AND s.ihr_status NOT IN ('IN_SERVICE', 'QUIT')
                                THEN '员工状态非法(' || s.ihr_status || ')' END,
                           CASE WHEN s.ihr_status = 'IN_SERVICE' AND s.ihr_hire_date IS NULL
                                THEN '在职无入职日期' END,
                           CASE WHEN COALESCE(s.ihr_dept_id, '') <> '' AND a.dept_id IS NULL
                                THEN '部门无法翻译(' || s.ihr_dept_id || ')' END,
                           CASE WHEN COALESCE(s.ihr_position_id, '') <> '' AND a.position_id IS NULL
                                THEN '岗位无法翻译(' || s.ihr_position_id || ')' END
                       ) AS reason
                FROM mdm_emp e
                LEFT JOIN staff_ods s ON s.emp_id = e.id
                LEFT JOIN latest_assign a ON a.emp_id = e.id
                WHERE e.is_deleted = 0
            )
            UPDATE mdm_emp m
            SET dq_flag = CASE WHEN COALESCE(j.reason, '') = '' THEN 0 ELSE 1 END,
                dq_reason = NULLIF(j.reason, ''),
                updated_at = NOW()
            FROM judged j
            WHERE m.id = j.id
              AND (m.dq_flag IS DISTINCT FROM CASE WHEN COALESCE(j.reason, '') = '' THEN 0 ELSE 1 END
                   OR m.dq_reason IS DISTINCT FROM NULLIF(j.reason, ''))
            """)
    int refreshQualityFlags();

    /**
     * 回填直属领导工号 —— 主档 direct_leader_no 仍为 iHR staffId 时，经 src_ref 换成上级工号
     *
     * <p>上级晚于下级入库时写入阶段反查不到工号，先保留 staffId，轮末统一转换。</p>
     *
     * @return 回填行数
     */
    @Update("""
            UPDATE mdm_emp m
            SET direct_leader_no = leader.emp_no,
                updated_at       = NOW()
            FROM mdm_emp_src_ref r
            JOIN mdm_emp leader ON leader.id = r.emp_id AND leader.is_deleted = 0
            WHERE r.src_sys_code = 'IHR'
              AND r.src_entity_type = 'STAFF'
              AND r.is_deleted = 0
              AND m.direct_leader_no = r.src_entity_id
              AND m.is_deleted = 0
              AND m.direct_leader_no <> leader.emp_no
            """)
    int backfillDirectLeaderNo();

    /**
     * 按质量标识查询人员主键集合（用于复算前后停发集合对比）
     *
     * @param dqFlag 质量标识：0-正常 1-存在质量问题
     * @return 人员主键列表
     */
    @Select("SELECT id FROM mdm_emp WHERE is_deleted = 0 AND dq_flag = #{dqFlag}")
    List<Long> selectIdsByDqFlag(@Param("dqFlag") int dqFlag);

    /**
     * 统计需告警的停发人员数（排除历史离职人员）
     *
     * <p>取数规则：mdm_emp → mdm_emp_src_ref（IHR/STAFF）→ ods_ihr_emp 最新快照。
     * 源状态为 QUIT、离职日期非空且早于 {@code quitBefore}（不含当日）的人员不计入告警，
     * 但其 dq_flag 仍保持 1（继续停发事件，避免触发质量恢复补发）；无快照或状态非离职仍纳入统计。</p>
     *
     * @param dqFlag     质量标识：0-正常 1-存在质量问题
     * @param quitBefore 离职日期豁免阈值（不含当日）
     * @return 需告警的停发人员数
     */
    @Select("""
            WITH latest_ods AS (
                SELECT DISTINCT ON (r.emp_id)
                       r.emp_id, o.ihr_status, o.ihr_leave_date
                FROM mdm_emp_src_ref r
                LEFT JOIN ods_ihr_emp o ON o.ihr_staff_id = r.src_entity_id AND o.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'STAFF'
                ORDER BY r.emp_id, o.updated_at DESC NULLS LAST
            )
            SELECT COUNT(1)
            FROM mdm_emp e
            LEFT JOIN latest_ods s ON s.emp_id = e.id
            WHERE e.is_deleted = 0
              AND e.dq_flag = #{dqFlag}
              AND NOT (s.ihr_status = 'QUIT'
                       AND s.ihr_leave_date IS NOT NULL
                       AND s.ihr_leave_date < #{quitBefore})
            """)
    int countAlertableBlocked(@Param("dqFlag") int dqFlag, @Param("quitBefore") LocalDate quitBefore);

    /**
     * 查询需告警的停发人员样例（告警文案用，排除历史离职人员）
     *
     * @param dqFlag     质量标识：0-正常 1-存在质量问题
     * @param quitBefore 离职日期豁免阈值（不含当日）
     * @param limit      返回条数上限
     * @return 人员样例（仅填充 id / empNo / empName / dqReason）
     */
    @Select("""
            WITH latest_ods AS (
                SELECT DISTINCT ON (r.emp_id)
                       r.emp_id, o.ihr_status, o.ihr_leave_date
                FROM mdm_emp_src_ref r
                LEFT JOIN ods_ihr_emp o ON o.ihr_staff_id = r.src_entity_id AND o.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'STAFF'
                ORDER BY r.emp_id, o.updated_at DESC NULLS LAST
            )
            SELECT e.id AS id, e.emp_no AS empNo, e.emp_name AS empName, e.dq_reason AS dqReason
            FROM mdm_emp e
            LEFT JOIN latest_ods s ON s.emp_id = e.id
            WHERE e.is_deleted = 0
              AND e.dq_flag = #{dqFlag}
              AND NOT (s.ihr_status = 'QUIT'
                       AND s.ihr_leave_date IS NOT NULL
                       AND s.ihr_leave_date < #{quitBefore})
            ORDER BY e.updated_at DESC, e.id DESC
            LIMIT #{limit}
            """)
    List<MdmEmpDO> selectAlertableBlocked(@Param("dqFlag") int dqFlag,
                                          @Param("quitBefore") LocalDate quitBefore,
                                          @Param("limit") int limit);
}
