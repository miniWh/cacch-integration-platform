-- ============================================================
-- 人员主数据变更事件分发（对齐部门域 V67 / V68）
--   1) mdm_emp_event.status：PENDING 单态 → NEW / DISPATCHED / IGNORED
--   2) 存量 PENDING 统一置 IGNORED（上线前历史事件不自动外发，由人工 reopen 后重放）
--   3) 新增 mdm_emp_event_delivery：每事件 × 每下游一条待核对投递明细
--   4) 新增 mdm_emp_target_ref：人员主档与下游实体的映射（企微 userid = 工号）
-- ============================================================

-- -------------------- 1. 事件状态三态 --------------------

ALTER TABLE mdm_emp_event ALTER COLUMN status SET DEFAULT 'NEW';

-- 删除历史 status 相关 CHECK（原单态约束），否则下方 PENDING → IGNORED 会被旧约束拦住
DO $$
DECLARE
    c record;
BEGIN
    FOR c IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'mdm_emp_event'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%status%'
    LOOP
        EXECUTE format('ALTER TABLE mdm_emp_event DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;

-- 存量事件全部归档为不分发，避免上线后一次性生成海量待核对明细
UPDATE mdm_emp_event SET status = 'IGNORED' WHERE status = 'PENDING';

ALTER TABLE mdm_emp_event
    ADD CONSTRAINT ck_mdm_emp_event_status CHECK (status IN ('NEW', 'DISPATCHED', 'IGNORED'));

COMMENT ON COLUMN mdm_emp_event.status IS
    '事件处理状态：NEW-待分发 / DISPATCHED-已生成投递明细 / IGNORED-不分发（人工重放）';

CREATE INDEX IF NOT EXISTS idx_mdm_emp_event_status_created
    ON mdm_emp_event (status, created_at) WHERE is_deleted = 0;

-- -------------------- 2. 投递明细（待人工核对参数） --------------------

CREATE TABLE IF NOT EXISTS mdm_emp_event_delivery
(
    id              BIGINT PRIMARY KEY,
    event_id        VARCHAR(64)  NOT NULL,
    emp_id          BIGINT       NOT NULL,
    target_sys_code VARCHAR(32)  NOT NULL,
    event_type      VARCHAR(32)  NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    retry_count     INTEGER      NOT NULL DEFAULT 0,
    last_error      VARCHAR(500),
    last_alert_at   TIMESTAMP,
    request_body    JSONB,
    response_body   JSONB,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted      SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT uk_mdm_emp_event_delivery UNIQUE (event_id, target_sys_code),
    CONSTRAINT ck_mdm_emp_event_delivery_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'PROCESSED', 'FAILED'))
);

COMMENT ON TABLE mdm_emp_event_delivery IS '人员变更事件投递明细';
COMMENT ON COLUMN mdm_emp_event_delivery.event_id IS '关联 mdm_emp_event.event_id（事件幂等键）';
COMMENT ON COLUMN mdm_emp_event_delivery.emp_id IS '关联 mdm_emp.id';
COMMENT ON COLUMN mdm_emp_event_delivery.target_sys_code IS '下游系统编码';
COMMENT ON COLUMN mdm_emp_event_delivery.event_type IS '事件类型（HIRE/LEAVE/REHIRE/TRANSFER/UPDATE，冗余用于排序）';
COMMENT ON COLUMN mdm_emp_event_delivery.status IS '投递状态：PENDING-待核对 / PROCESSING-处理中 / PROCESSED-已核对通过 / FAILED-核对不通过（人工恢复）';
COMMENT ON COLUMN mdm_emp_event_delivery.request_body IS '拟推送参数';
COMMENT ON COLUMN mdm_emp_event_delivery.response_body IS '下游响应参数';
COMMENT ON COLUMN mdm_emp_event_delivery.last_alert_at IS '最近一次失败通知时间';

CREATE INDEX IF NOT EXISTS idx_mdm_emp_event_delivery_pending
    ON mdm_emp_event_delivery (target_sys_code, status, created_at) WHERE is_deleted = 0;

CREATE INDEX IF NOT EXISTS idx_mdm_emp_event_delivery_emp
    ON mdm_emp_event_delivery (emp_id, status) WHERE is_deleted = 0;

-- -------------------- 3. 下游实体映射 --------------------

CREATE TABLE IF NOT EXISTS mdm_emp_target_ref
(
    id               BIGINT PRIMARY KEY,
    emp_id           BIGINT      NOT NULL,
    target_sys_code  VARCHAR(32) NOT NULL,
    target_entity_id VARCHAR(64) NOT NULL,
    created_at       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted       SMALLINT    NOT NULL DEFAULT 0,
    CONSTRAINT uk_mdm_emp_target_ref UNIQUE (emp_id, target_sys_code)
);

COMMENT ON TABLE mdm_emp_target_ref IS '人员主档与下游系统实体映射';
COMMENT ON COLUMN mdm_emp_target_ref.emp_id IS '关联 mdm_emp.id';
COMMENT ON COLUMN mdm_emp_target_ref.target_sys_code IS '下游系统编码';
COMMENT ON COLUMN mdm_emp_target_ref.target_entity_id IS '下游实体 ID';
