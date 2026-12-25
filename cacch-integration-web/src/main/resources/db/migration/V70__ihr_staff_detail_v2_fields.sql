-- =============================================
-- V70: 员工信息详情 V2 接入 —— 补充英文名与直属领导
--   1. 数据源由「员工基本信息」切换为「员工信息详情 V2」（stg_ihr_emp.raw_json 存 V2 原文，列不变）
--   2. ods_ihr_emp 新增英文名、直属领导两列
--   3. mdm_emp 主档新增同义两列，供企微成员同步参数（alias / direct_leader）直接取数
--   4. 存量行两列为空，首轮同步后自动回填
-- =============================================

ALTER TABLE ods_ihr_emp ADD COLUMN IF NOT EXISTS ihr_english_name     VARCHAR(128);
ALTER TABLE ods_ihr_emp ADD COLUMN IF NOT EXISTS ihr_direct_leader_no VARCHAR(64);

COMMENT ON COLUMN ods_ihr_emp.ihr_english_name     IS '英文姓名';
COMMENT ON COLUMN ods_ihr_emp.ihr_direct_leader_no IS '直属领导 iHR 员工 ID';

ALTER TABLE mdm_emp ADD COLUMN IF NOT EXISTS english_name     VARCHAR(128);
ALTER TABLE mdm_emp ADD COLUMN IF NOT EXISTS direct_leader_no VARCHAR(64);

COMMENT ON COLUMN mdm_emp.english_name     IS '英文姓名';
COMMENT ON COLUMN mdm_emp.direct_leader_no IS '直属领导 iHR 员工 ID';
