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
     * <p>取数规则：以规范化层为准 —— 员工取 ods_ihr_emp 最新快照，部门链按
     * ods_ihr_dept 的 ihr_dept_id → parent_id 递归向上（最多 20 级并按已访问 ID 防环），
     * 负责人编号/姓名直接取 ods_ihr_emp；负责人主档 ID 经 mdm_emp_src_ref 反查，
     * 主档缺失时该字段为空，但不影响部门链与负责人编号。</p>
     *
     * @param empNo 人员编号（非空）
     * @return 每级一行的部门层级结果，按 level_no 升序；人员不存在或规范化层无快照时返回空列表
     */
    @Select("""
            WITH RECURSIVE
            emp AS (
                -- 员工取规范化层最新快照，不依赖人员主档是否存在
                SELECT ihr_staff_id, ihr_staff_no, ihr_staff_name, ihr_dept_id
                FROM ods_ihr_emp
                WHERE is_deleted = 0
                  AND ihr_staff_no = #{empNo}
            ),
            dept_tree AS (
                -- 锚点：员工快照所在部门，按 iHR 部门 ID 关联
                SELECT d.ihr_dept_id,
                       d.department_code,
                       d.dept_name,
                       d.parent_id,
                       d.principal_staff_id,
                       1 AS level_no,
                       ARRAY[d.ihr_dept_id::text] AS path_ids
                FROM emp e
                JOIN ods_ihr_dept d
                  ON d.ihr_dept_id = e.ihr_dept_id
                 AND d.is_deleted = 0
                UNION ALL
                -- 递归：按 iHR 上级部门 ID 逐级向上，最多 20 级并按已访问 ID 防环
                SELECT p.ihr_dept_id,
                       p.department_code,
                       p.dept_name,
                       p.parent_id,
                       p.principal_staff_id,
                       t.level_no + 1,
                       t.path_ids || p.ihr_dept_id::text
                FROM ods_ihr_dept p
                JOIN dept_tree t ON p.ihr_dept_id = t.parent_id
                WHERE p.is_deleted = 0
                  AND t.level_no < 20
                  AND NOT (p.ihr_dept_id::text = ANY(t.path_ids))
            ),
            leader_ref AS (
                -- 负责人 iHR staffId → 人员主档 ID，仅用于回填 principalEmpId
                SELECT r.src_entity_id AS staff_id,
                       MIN(r.emp_id)   AS emp_id
                FROM mdm_emp_src_ref r
                JOIN mdm_emp e2 ON e2.id = r.emp_id AND e2.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'STAFF'
                GROUP BY r.src_entity_id
            )
            SELECT e.ihr_staff_no     AS emp_no,
                   e.ihr_staff_name   AS emp_name,
                   t.level_no         AS level_no,
                   t.department_code  AS dept_code,
                   t.dept_name        AS dept_name,
                   lr.emp_id          AS principal_emp_id,
                   lo.ihr_staff_no    AS leader_no,
                   lo.ihr_staff_name  AS leader_name
            FROM emp e
            LEFT JOIN dept_tree  t  ON TRUE
            LEFT JOIN leader_ref lr ON lr.staff_id = t.principal_staff_id
            LEFT JOIN ods_ihr_emp lo ON lo.ihr_staff_id = t.principal_staff_id
                                    AND lo.is_deleted = 0
            ORDER BY e.ihr_staff_no, t.level_no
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
