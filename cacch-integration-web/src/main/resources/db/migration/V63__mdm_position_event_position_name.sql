-- =============================================
-- V63: mdm_position_event 快照列对齐职级/职务（position_code → position_name）
--
--   职级事件表使用 position_grade_name、职务事件表使用 job_title_name，
--   岗位事件表原为 position_code，语义不一致；本次改名为 position_name。
--
--   存量事件行该列值仍为改造前写入的职位编号（历史快照保留原值），
--   历史数据统一在上线前处理，本脚本不做数据订正。
-- =============================================

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_name = 'mdm_position_event'
          AND column_name = 'position_code'
    ) THEN
        ALTER TABLE mdm_position_event RENAME COLUMN position_code TO position_name;
    END IF;
END $$;

COMMENT ON COLUMN mdm_position_event.position_name IS '事件发生时职位名称（快照）';

COMMENT ON COLUMN mdm_position_event.payload IS '事件明细JSON（meta/before/after审计快照）';
