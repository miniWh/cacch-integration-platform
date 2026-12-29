package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 部门主数据主档 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmDeptMapper extends BaseMapper<MdmDeptDO> {

    /**
     * 按部门编码取最新主档 ID（dept_code 无唯一约束，按更新时间倒序取一条）
     *
     * <p>用于落库时将 iHR {@code parentDepartmentCode} 翻译为主数据侧上级部门 ID。</p>
     *
     * @param deptCode 部门编码（非空）
     * @return 主档 ID；部门不存在时返回 null
     */
    @Select("SELECT id FROM mdm_dept "
            + "WHERE is_deleted = 0 AND dept_code = #{deptCode} "
            + "ORDER BY updated_at DESC, id DESC LIMIT 1")
    Long selectLatestIdByDeptCode(@Param("deptCode") String deptCode);

    /**
     * 用数据库事务时间刷新主档更新时间
     *
     * <p>与贴源、规范化、来源映射、事件写入处于同一事务，{@code NOW()} 返回事务开始时间，
     * 保证各表 {@code updated_at} 严格相等；避免应用侧时钟与数据库时钟产生毫秒偏差。</p>
     *
     * @param deptId 主档 ID
     */
    @Update("UPDATE mdm_dept SET updated_at = NOW() WHERE id = #{deptId} AND is_deleted = 0")
    void touchUpdatedAt(@Param("deptId") Long deptId);

    /**
     * 按员工来源映射取员工主档 ID（部门负责人翻译）
     *
     * <p>翻译口径：iHR staffId → {@code mdm_emp_src_ref} → {@code mdm_emp.id}，
     * 员工主档缺失或已逻辑删除视为翻译失败。</p>
     *
     * @param srcSysCode    来源系统编码（如 IHR）
     * @param srcEntityType 源系统实体类型（如 STAFF）
     * @param srcEntityId   源系统实体 ID（如 iHR staffId）
     * @return 员工主档 ID；翻译不到时返回 null
     */
    @Select("SELECT r.emp_id FROM mdm_emp_src_ref r "
            + "JOIN mdm_emp e ON e.id = r.emp_id AND e.is_deleted = 0 "
            + "WHERE r.is_deleted = 0 "
            + "  AND r.src_sys_code = #{srcSysCode} "
            + "  AND r.src_entity_type = #{srcEntityType} "
            + "  AND r.src_entity_id = #{srcEntityId} "
            + "LIMIT 1")
    Long selectEmpIdBySrcEntity(@Param("srcSysCode") String srcSysCode,
                                @Param("srcEntityType") String srcEntityType,
                                @Param("srcEntityId") String srcEntityId);

    /**
     * 引用回填：按 ods 源快照补齐/纠正主档的上级部门 ID 与负责人 ID
     *
     * <p>上级部门仅补齐空值；负责人优先取 ods 源快照经 {@code mdm_emp_src_ref} 的最新翻译结果，
     * 翻译不到时保留仍有效的主档引用，主档引用已失效（悬空）则置空，避免下游按 id 引用断链。
     * 用于解决同批次父子部门乱序到达、负责人主档晚于部门建档、以及员工主档重建导致
     * 部门负责人 ID 失效等场景。</p>
     *
     * @return 实际回填或纠正的记录数
     */
    @Update("""
            WITH parent_map AS (
                SELECT DISTINCT ON (dept_code) dept_code, id
                FROM mdm_dept
                WHERE is_deleted = 0
                  AND dept_code IS NOT NULL
                  AND dept_code <> ''
                ORDER BY dept_code, updated_at DESC, id DESC
            ),
            src_ods AS (
                SELECT r.dept_id, o.parent_department_code, o.principal_staff_id
                FROM mdm_dept_src_ref r
                JOIN ods_ihr_dept o ON o.ihr_dept_uuid = r.src_entity_id AND o.is_deleted = 0
                WHERE r.is_deleted = 0
                  AND r.src_sys_code = 'IHR'
                  AND r.src_entity_type = 'DEPT'
            ),
            emp_map AS (
                SELECT DISTINCT ON (src_entity_id) src_entity_id, emp_id
                FROM mdm_emp_src_ref
                WHERE is_deleted = 0
                  AND src_sys_code = 'IHR'
                  AND src_entity_type = 'STAFF'
                ORDER BY src_entity_id, id
            )
            UPDATE mdm_dept d
            SET parent_dept_id = COALESCE(d.parent_dept_id, pm.id),
                principal_emp_id = COALESCE(em.emp_id,
                    CASE WHEN EXISTS (SELECT 1 FROM mdm_emp e
                                      WHERE e.id = d.principal_emp_id AND e.is_deleted = 0)
                         THEN d.principal_emp_id END),
                updated_at = NOW()
            FROM src_ods s
            LEFT JOIN parent_map pm ON pm.dept_code = s.parent_department_code
            LEFT JOIN emp_map    em ON em.src_entity_id = s.principal_staff_id
            WHERE d.id = s.dept_id
              AND d.is_deleted = 0
              AND ((d.parent_dept_id IS NULL AND pm.id IS NOT NULL)
                   OR (em.emp_id IS NOT NULL AND d.principal_emp_id IS DISTINCT FROM em.emp_id)
                   OR (d.principal_emp_id IS NOT NULL
                       AND NOT EXISTS (SELECT 1 FROM mdm_emp e
                                       WHERE e.id = d.principal_emp_id AND e.is_deleted = 0)))
            """)
    int backfillReferences();

    /**
     * 清理部门主档中指向已失效员工的负责人引用
     *
     * <p>覆盖没有 ods 源快照可回填的部门：只要 {@code principal_emp_id} 指向的员工
     * 不存在或已逻辑删除，即置空，等待后续回填或由质量门禁标记。</p>
     *
     * @return 清理的记录数
     */
    @Update("""
            UPDATE mdm_dept d
            SET principal_emp_id = NULL, updated_at = NOW()
            WHERE d.is_deleted = 0
              AND d.principal_emp_id IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM mdm_emp e
                              WHERE e.id = d.principal_emp_id AND e.is_deleted = 0)
            """)
    int clearDanglingPrincipal();

    /**
     * 质量门禁复算：按落库同一口径重算全部 iHR 部门主档的 {@code dq_flag} / {@code dq_reason}
     *
     * <p>判定项：部门编码、部门名称、部门状态合法性；上级部门编码非空但翻译不到；
     * 负责人 staffId 非空但翻译不到；ods 源快照缺失。任一项命中即 {@code dq_flag=1}。
     * 根部门（ods {@code ihr_dept_id='0'}）整体跳过判定，恒为正常。
     * 仅更新判定结果发生变化的行。</p>
     *
     * @return 实际变更判定结果的记录数
     */
    @Update("""
            WITH judged AS (
                SELECT DISTINCT ON (d.id)
                       d.id,
                       d.dept_code,
                       d.dept_name,
                       d.dept_status,
                       d.parent_dept_id,
                       d.principal_emp_id,
                       o.ihr_dept_uuid,
                       o.ihr_dept_id,
                       o.parent_department_code,
                       o.principal_staff_id
                FROM mdm_dept d
                LEFT JOIN mdm_dept_src_ref r
                       ON r.dept_id = d.id
                      AND r.src_sys_code = 'IHR'
                      AND r.src_entity_type = 'DEPT'
                      AND r.is_deleted = 0
                LEFT JOIN ods_ihr_dept o
                       ON o.ihr_dept_uuid = r.src_entity_id
                      AND o.is_deleted = 0
                WHERE d.is_deleted = 0
                  AND d.src_sys_code = 'IHR'
                ORDER BY d.id, o.updated_at DESC NULLS LAST
            ),
            reasoned AS (
                SELECT j.id,
                       CASE WHEN COALESCE(j.ihr_dept_id, '') = '0' THEN ''
                            ELSE CONCAT_WS('；',
                                CASE WHEN COALESCE(j.dept_code, '') = '' THEN '部门编码为空' END,
                                CASE WHEN COALESCE(j.dept_name, '') = '' THEN '部门名称为空' END,
                                CASE WHEN COALESCE(j.dept_status, '') NOT IN ('ENABLE', 'DISABLE')
                                     THEN '部门状态非法(值=' || COALESCE(j.dept_status, '空') || ')' END,
                                CASE WHEN j.ihr_dept_uuid IS NULL THEN '源数据缺失(ods_ihr_dept 无记录)' END,
                                CASE WHEN COALESCE(j.parent_department_code, '') <> '' AND j.parent_dept_id IS NULL
                                     THEN '上级部门编码无法翻译(' || j.parent_department_code || ')' END,
                                CASE WHEN COALESCE(j.principal_staff_id, '') <> '' AND j.principal_emp_id IS NULL
                                     THEN '负责人无法翻译(' || j.principal_staff_id || ')' END
                            )
                       END AS reason
                FROM judged j
            )
            UPDATE mdm_dept m
            SET dq_flag = CASE WHEN x.reason = '' THEN 0 ELSE 1 END,
                dq_reason = NULLIF(x.reason, ''),
                updated_at = NOW()
            FROM reasoned x
            WHERE m.id = x.id
              AND (m.dq_flag IS DISTINCT FROM (CASE WHEN x.reason = '' THEN 0 ELSE 1 END)
                   OR m.dq_reason IS DISTINCT FROM NULLIF(x.reason, ''))
            """)
    int refreshQualityFlags();

    /**
     * 查询指定质量标识的部门主档 ID 集合
     *
     * @param dqFlag 质量标识（0-正常 1-存在质量问题）
     * @return 部门主档 ID 列表；无匹配时返回空列表
     */
    @Select("SELECT id FROM mdm_dept WHERE is_deleted = 0 AND dq_flag = #{dqFlag}")
    List<Long> selectDeptIdsByDqFlag(@Param("dqFlag") int dqFlag);

    /**
     * 查询指定质量标识的部门主档明细（告警样例用）
     *
     * <p>附带 iHR 源侧标识：{@code ihr_dept_uuid} 取自 {@code mdm_dept_src_ref}（一个部门仅取一条），
     * {@code ihr_dept_id} 取自 {@code ods_ihr_dept} 源快照；无映射时对应字段为 null，
     * 便于告警正文定位到源系统记录。</p>
     *
     * @param dqFlag 质量标识（0-正常 1-存在质量问题）
     * @param limit  最多返回条数
     * @return 部门主档列表；无匹配时返回空列表
     */
    @Select("SELECT d.id, d.dept_code, d.dept_name, d.parent_dept_id, d.dept_type, d.dept_status, "
            + "       d.principal_emp_id, d.sequence, d.src_sys_code, d.dq_flag, d.dq_reason, "
            + "       d.created_at, d.updated_at, d.is_deleted, "
            + "       r.src_entity_id AS ihr_dept_uuid, o.ihr_dept_id AS ihr_dept_id "
            + "FROM mdm_dept d "
            + "LEFT JOIN (SELECT DISTINCT ON (dept_id) dept_id, src_entity_id "
            + "           FROM mdm_dept_src_ref "
            + "           WHERE is_deleted = 0 AND src_sys_code = 'IHR' AND src_entity_type = 'DEPT' "
            + "           ORDER BY dept_id, id) r ON r.dept_id = d.id "
            + "LEFT JOIN ods_ihr_dept o ON o.ihr_dept_uuid = r.src_entity_id AND o.is_deleted = 0 "
            + "WHERE d.is_deleted = 0 AND d.dq_flag = #{dqFlag} "
            + "ORDER BY d.updated_at DESC, d.id DESC LIMIT #{limit}")
    List<MdmDeptDO> selectByDqFlag(@Param("dqFlag") int dqFlag, @Param("limit") int limit);
}
