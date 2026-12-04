-- =============================================
-- V57: 共享盘目录治理记录表新增国内登记名称（REQ-OA-002 业务变更）
-- L1 调整为「国内登记名称（项目编号）」，需留存国内登记名称快照
-- =============================================

ALTER TABLE t_integration_oa_reg_share_dir_provision
    ADD COLUMN IF NOT EXISTS domestic_reg_name VARCHAR(512);

COMMENT ON COLUMN t_integration_oa_reg_share_dir_provision.domestic_reg_name IS '国内登记名称';
