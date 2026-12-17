-- =============================================
-- V66: 人员主数据治理（MDM）质量标识与内部引用
--   1. mdm_emp 增加 dq_flag / dq_reason（质量门禁：停发事件，主档照常写）
--   2. mdm_emp 删除 src_sys_code（来源系统已由 mdm_emp_src_ref 表达）
--   3. mdm_emp_org_assign 增加 dept_id / position_id（翻译后的内部主键）
-- =============================================

-- ---------- 1. mdm_emp 质量标识 ----------
ALTER TABLE mdm_emp ADD COLUMN IF NOT EXISTS dq_flag   SMALLINT     NOT NULL DEFAULT 0;
ALTER TABLE mdm_emp ADD COLUMN IF NOT EXISTS dq_reason VARCHAR(512);

COMMENT ON COLUMN mdm_emp.dq_flag   IS '数据质量标记：0-正常 1-存在质量问题（停发事件）';
COMMENT ON COLUMN mdm_emp.dq_reason IS '数据质量问题原因';

CREATE INDEX IF NOT EXISTS idx_mdm_emp_dq_flag
    ON mdm_emp(dq_flag) WHERE is_deleted = 0;

-- ---------- 2. mdm_emp 删除来源系统列 ----------
ALTER TABLE mdm_emp DROP COLUMN IF EXISTS src_sys_code;

-- ---------- 3. mdm_emp_org_assign 内部引用 ----------
ALTER TABLE mdm_emp_org_assign ADD COLUMN IF NOT EXISTS dept_id     BIGINT;
ALTER TABLE mdm_emp_org_assign ADD COLUMN IF NOT EXISTS position_id BIGINT;

COMMENT ON COLUMN mdm_emp_org_assign.dept_id     IS '部门内部主键';
COMMENT ON COLUMN mdm_emp_org_assign.position_id IS '岗位内部主键';

CREATE INDEX IF NOT EXISTS idx_mdm_emp_org_assign_dept
    ON mdm_emp_org_assign(dept_id) WHERE is_deleted = 0;

CREATE INDEX IF NOT EXISTS idx_mdm_emp_org_assign_position
    ON mdm_emp_org_assign(position_id) WHERE is_deleted = 0;
