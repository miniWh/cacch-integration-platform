-- ============================================================
-- V67: 部门事件多下游分发 —— 事件源状态改造 + 投递明细 + 下游映射
-- 说明：部门事件由「单下游直推」改为「事件源 + 投递明细」两阶段模型，
--       新增下游只需在投递明细中增加 target_sys_code 维度，不需改动事件生成逻辑。
-- ============================================================

-- ==================== 1. 事件源表：状态语义改造 ====================
-- PENDING（待消费）→ NEW（待分发）
ALTER TABLE mdm_dept_event ALTER COLUMN status SET DEFAULT 'NEW';

-- 存量历史事件统一归档为「不分发」，由人工决定是否重放（置回 NEW）
UPDATE mdm_dept_event
SET status = 'IGNORED', updated_at = NOW()
WHERE status NOT IN ('NEW', 'DISPATCHED', 'IGNORED');

ALTER TABLE mdm_dept_event
    ADD CONSTRAINT ck_mdm_dept_event_status
        CHECK (status IN ('NEW', 'DISPATCHED', 'IGNORED'));

CREATE INDEX IF NOT EXISTS idx_mdm_dept_event_status_created
    ON mdm_dept_event (status, created_at)
    WHERE is_deleted = 0;

COMMENT ON COLUMN mdm_dept_event.status IS '处理状态：NEW-待分发, DISPATCHED-已生成投递, IGNORED-不分发';

-- ==================== 2. 投递明细表 ====================
CREATE TABLE IF NOT EXISTS mdm_dept_event_delivery
(
    id              BIGINT       NOT NULL,
    event_id        VARCHAR(64)  NOT NULL,
    dept_id         BIGINT       NOT NULL,
    target_sys_code VARCHAR(32)  NOT NULL,
    event_type      VARCHAR(32)  NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    retry_count     INT          NOT NULL DEFAULT 0,
    last_error      VARCHAR(500),
    last_alert_at   TIMESTAMP(6),
    created_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted      SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT pk_mdm_dept_event_delivery PRIMARY KEY (id),
    CONSTRAINT uk_mdm_dept_event_delivery UNIQUE (event_id, target_sys_code),
    CONSTRAINT ck_mdm_dept_event_delivery_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'PROCESSED', 'FAILED'))
);

COMMENT ON TABLE mdm_dept_event_delivery IS '部门变更事件向下游系统的投递明细';
COMMENT ON COLUMN mdm_dept_event_delivery.event_id IS '关联 mdm_dept_event.event_id';
COMMENT ON COLUMN mdm_dept_event_delivery.dept_id IS '关联 mdm_dept.id';
COMMENT ON COLUMN mdm_dept_event_delivery.target_sys_code IS '下游系统编码：WECOM-企业微信通讯录';
COMMENT ON COLUMN mdm_dept_event_delivery.event_type IS '事件类型冗余：CREATE/UPDATE/DISABLE，用于认领排序';
COMMENT ON COLUMN mdm_dept_event_delivery.status IS '投递状态：PENDING-待投递, PROCESSING-投递中, PROCESSED-已成功, FAILED-业务失败待人工';
COMMENT ON COLUMN mdm_dept_event_delivery.retry_count IS '累计重试次数（不设上限）';
COMMENT ON COLUMN mdm_dept_event_delivery.last_error IS '最近一次失败原因';
COMMENT ON COLUMN mdm_dept_event_delivery.last_alert_at IS '最近一次失败通知时间，用于推送去重';

CREATE INDEX IF NOT EXISTS idx_mdm_dept_event_delivery_claim
    ON mdm_dept_event_delivery (target_sys_code, status, event_type, created_at)
    WHERE is_deleted = 0;

-- ==================== 3. 下游映射表 ====================
CREATE TABLE IF NOT EXISTS mdm_dept_target_ref
(
    id               BIGINT       NOT NULL,
    dept_id          BIGINT       NOT NULL,
    target_sys_code  VARCHAR(32)  NOT NULL,
    target_entity_id VARCHAR(64)  NOT NULL,
    created_at       TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted       SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT pk_mdm_dept_target_ref PRIMARY KEY (id),
    CONSTRAINT uk_mdm_dept_target_ref UNIQUE (dept_id, target_sys_code),
    CONSTRAINT fk_mdm_dept_target_ref_dept FOREIGN KEY (dept_id) REFERENCES mdm_dept (id)
);

COMMENT ON TABLE mdm_dept_target_ref IS '部门主数据向下游系统的实体映射（主数据 → 下游 ID，与来源映射 mdm_dept_src_ref 方向相反）';
COMMENT ON COLUMN mdm_dept_target_ref.dept_id IS '关联 mdm_dept.id';
COMMENT ON COLUMN mdm_dept_target_ref.target_sys_code IS '下游系统编码：WECOM-企业微信通讯录';
COMMENT ON COLUMN mdm_dept_target_ref.target_entity_id IS '下游系统实体 ID（如企微部门 id）';
