-- =============================================
-- V65: mdm_dept 去源系统标识 + 数据质量门禁
--
--   1) 主档不再存储源系统非业务字段值：
--        parent_dept_code   → parent_dept_id    （mdm_dept.id，父子关系留存主数据侧标识）
--        principal_staff_id → principal_emp_id  （mdm_emp.id，负责人经员工来源映射表翻译）
--   2) 新增数据质量门禁列：
--        dq_flag   : 0-正常  1-存在质量问题（停发变更事件，主档与来源映射照常写入）
--        dq_reason : 质量问题原因（人工排查用）
--   3) 存量回填：parent_dept_id / principal_emp_id 由旧列翻译，翻译不到置空；
--      旧列及其索引在回填与质检判定完成后删除。
-- =============================================

-- ---------- 1. 新增主数据侧引用列与质量门禁列 ----------
ALTER TABLE mdm_dept ADD COLUMN IF NOT EXISTS parent_dept_id    BIGINT;
ALTER TABLE mdm_dept ADD COLUMN IF NOT EXISTS principal_emp_id  BIGINT;
ALTER TABLE mdm_dept ADD COLUMN IF NOT EXISTS dq_flag           SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE mdm_dept ADD COLUMN IF NOT EXISTS dq_reason         VARCHAR(500);

COMMENT ON COLUMN mdm_dept.parent_dept_id   IS '上级部门ID';
COMMENT ON COLUMN mdm_dept.principal_emp_id IS '部门负责人ID';
COMMENT ON COLUMN mdm_dept.dq_flag          IS '数据质量标识：0-正常 1-存在质量问题（停发变更事件）';
COMMENT ON COLUMN mdm_dept.dq_reason        IS '数据质量问题原因';

-- ---------- 2. 引用列索引（仅未删除行参与查询） ----------
CREATE INDEX IF NOT EXISTS idx_mdm_dept_parent_dept_id
    ON mdm_dept(parent_dept_id) WHERE is_deleted = 0;

CREATE INDEX IF NOT EXISTS idx_mdm_dept_principal_emp_id
    ON mdm_dept(principal_emp_id) WHERE is_deleted = 0;

-- ---------- 6. 删除源系统非业务字段（主档只保留主数据本体） ----------
DROP INDEX IF EXISTS idx_mdm_dept_parent_code;
ALTER TABLE mdm_dept DROP COLUMN IF EXISTS parent_dept_code;
ALTER TABLE mdm_dept DROP COLUMN IF EXISTS principal_staff_id;
