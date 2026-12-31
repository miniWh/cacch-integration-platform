-- =============================================
-- V71: AIOT（旷视）组织台账表 mdm_aiot_org
--   1) AIOT 组织树为扁平列表（orgUuid/orgName/parentUuid/childNum/childTotal）
--   2) 每个 AIOT 组织唯一关联一个主数据部门 mdm_dept.id（允许为空：未桥接成功）
--   3) AIOT 作为新来源系统：桥接命中则复用既有部门（多源融合），
--      否则以 src_sys_code=AIOT 在 mdm_dept 新建并登记 mdm_dept_src_ref
--   桥接链路：organizationsdepartment.megvii_uuid → organizationsdepartment.id
--            → ods_ihr_dept.ihr_dept_id → ods_ihr_dept.ihr_dept_uuid
--            → mdm_dept_src_ref(src_sys_code='IHR') → mdm_dept.id
-- =============================================

CREATE TABLE IF NOT EXISTS mdm_aiot_org (
    id              BIGINT       NOT NULL,                  -- 内部主键（雪花生成）
    org_uuid        VARCHAR(64)  NOT NULL,                  -- AIOT 组织 UUID（根为 0）
    parent_org_uuid VARCHAR(64),                            -- AIOT 上级组织 UUID（根为 -1）
    org_name        VARCHAR(256) NOT NULL,                  -- AIOT 组织名称（源侧快照）
    child_num       INT          NOT NULL DEFAULT 0,        -- AIOT 直属子节点数
    child_total     INT          NOT NULL DEFAULT 0,        -- AIOT 子孙节点总数
    dept_id         BIGINT,                                 -- 关联 mdm_dept.id（未桥接为空）
    dq_flag         SMALLINT     NOT NULL DEFAULT 0,        -- 数据质量标识：0-正常 1-异常
    dq_reason       VARCHAR(500),                           -- 数据质量问题原因
    row_hash        VARCHAR(64)  NOT NULL,                  -- 变更检测哈希（不含子节点统计）
    etl_batch_no    VARCHAR(64),                            -- 最近一次同步批次号
    last_sync_at    TIMESTAMP,                              -- 最近一次同步时间
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted      SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_aiot_org PRIMARY KEY (id),
    CONSTRAINT uk_mdm_aiot_org_uuid UNIQUE (org_uuid),
    CONSTRAINT fk_mdm_aiot_org_dept FOREIGN KEY (dept_id) REFERENCES mdm_dept (id)
);

COMMENT ON TABLE  mdm_aiot_org                 IS 'AIOT组织台账表';
COMMENT ON COLUMN mdm_aiot_org.id              IS '内部主键';
COMMENT ON COLUMN mdm_aiot_org.org_uuid        IS 'AIOT组织UUID';
COMMENT ON COLUMN mdm_aiot_org.parent_org_uuid IS 'AIOT上级组织UUID';
COMMENT ON COLUMN mdm_aiot_org.org_name        IS 'AIOT组织名称';
COMMENT ON COLUMN mdm_aiot_org.child_num       IS 'AIOT直属子节点数';
COMMENT ON COLUMN mdm_aiot_org.child_total     IS 'AIOT子孙节点总数';
COMMENT ON COLUMN mdm_aiot_org.dept_id         IS '主数据部门ID';
COMMENT ON COLUMN mdm_aiot_org.dq_flag         IS '数据质量标识：0-正常 1-异常';
COMMENT ON COLUMN mdm_aiot_org.dq_reason       IS '数据质量问题原因';
COMMENT ON COLUMN mdm_aiot_org.row_hash        IS '变更检测哈希';
COMMENT ON COLUMN mdm_aiot_org.etl_batch_no    IS '最近一次同步批次号';
COMMENT ON COLUMN mdm_aiot_org.last_sync_at    IS '最近一次同步时间';
COMMENT ON COLUMN mdm_aiot_org.created_at      IS '记录创建时间';
COMMENT ON COLUMN mdm_aiot_org.updated_at      IS '记录更新时间';
COMMENT ON COLUMN mdm_aiot_org.is_deleted      IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_aiot_org_parent
    ON mdm_aiot_org(parent_org_uuid) WHERE is_deleted = 0;

CREATE INDEX IF NOT EXISTS idx_mdm_aiot_org_dept
    ON mdm_aiot_org(dept_id) WHERE is_deleted = 0;
