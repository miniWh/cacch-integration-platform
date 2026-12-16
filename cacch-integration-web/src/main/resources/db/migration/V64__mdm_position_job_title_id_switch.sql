  -- =============================================
-- V64: mdm_position.job_title_id 切换为 mdm_job_title.id（BIGINT）
--
--   各层 job_title_id 职责（分层单一原则）：
--     stg_ihr_position.raw_json          → 贴源原文，含完整 iHR 报文
--     ods_ihr_position.job_title_id      → VARCHAR(64) 保持不动，存 iHR 原始职务 UUID
--                                          （ODS 职责：完整源系统快照，不持有主数据标识）
--     mdm_position.job_title_id          → BIGINT 存 mdm_job_title.id（翻译结果）
--                                          （主档职责：纯主数据语义，所有引用都是主数据侧标识）
--
--   翻译路径（由 Service 层 translateJobTitleId 实现，DB 脚本不包含逻辑）:
--     iHR jobTitleId(UUID) → mdm_job_title_src_ref(src_sys_code=IHR,
--     src_entity_type=JOB_TITLE, src_entity_id=iHR 职务 UUID) → mdm_job_title.id
--   翻译失败置 null，岗位落库降级不阻断；更新场景保留主档原值。
--
--   存量数据：历史 UUID 字符串无法转换为 BIGINT，统一置 NULL，不做数据订正
--   （历史数据由上线前统一清理，不在功能脚本内处理）。
-- =============================================

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'mdm_position'
          AND column_name = 'job_title_id'
          AND data_type <> 'bigint'
    ) THEN
        ALTER TABLE mdm_position
            ALTER COLUMN job_title_id TYPE BIGINT
                USING CASE WHEN job_title_id ~ '^\d+$' THEN job_title_id::BIGINT ELSE NULL END;
    END IF;
END $$;

COMMENT ON COLUMN mdm_position.job_title_id IS '职务ID';
