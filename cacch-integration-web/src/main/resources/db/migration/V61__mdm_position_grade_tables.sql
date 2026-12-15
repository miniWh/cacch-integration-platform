-- =============================================
-- V61: 职级主数据治理（MDM）iHR 职级同步 5 张表
--   链路: stg_ihr_position_grade(贴源) → ods_ihr_position_grade(规范化)
--         → mdm_position_grade(职级主档) + mdm_position_grade_event(事件)
--         + mdm_position_grade_src_ref(来源映射)
--   表前缀 stg_/ods_/mdm_ 为 MDM 数据治理专用（与 V35 人员、V41 部门、V43 岗位同约定）
--   数据来源: ORG_POSITION_GRADE_LIST_PATH 职级清单（无请求参数、无分页，一次返回全量）
-- =============================================

-- ---------- 1. stg_ihr_position_grade 贴源层：iHR 原始报文 ----------
CREATE TABLE IF NOT EXISTS stg_ihr_position_grade (
    id                      BIGINT       NOT NULL,          -- 内部主键（MyBatis-Plus 雪花生成）
    etl_batch_no            VARCHAR(64)  NOT NULL,          -- ETL 批次号（每轮拉取生成，GRADE+yyyyMMddHHmmssSSS）
    ihr_position_grade_uuid VARCHAR(64)  NOT NULL,          -- iHR 职级 UUID（业务唯一标识）
    raw_json                JSONB,                          -- iHR 原始响应报文（含未映射字段，贴源留底）
    http_status             SMALLINT,                       -- 拉取时 HTTP 状态码（成功路径恒 200）
    created_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted              SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_stg_ihr_position_grade PRIMARY KEY (id),
    CONSTRAINT uk_stg_ihr_position_grade_batch_uuid UNIQUE (etl_batch_no, ihr_position_grade_uuid)
);

COMMENT ON TABLE  stg_ihr_position_grade                         IS 'iHR职级贴源表';
COMMENT ON COLUMN stg_ihr_position_grade.id                      IS '内部主键';
COMMENT ON COLUMN stg_ihr_position_grade.etl_batch_no            IS 'ETL批次号';
COMMENT ON COLUMN stg_ihr_position_grade.ihr_position_grade_uuid IS 'iHR职级UUID';
COMMENT ON COLUMN stg_ihr_position_grade.raw_json                IS 'iHR原始响应报文';
COMMENT ON COLUMN stg_ihr_position_grade.http_status             IS '拉取时HTTP状态码';
COMMENT ON COLUMN stg_ihr_position_grade.created_at              IS '记录创建时间';
COMMENT ON COLUMN stg_ihr_position_grade.updated_at              IS '记录更新时间';
COMMENT ON COLUMN stg_ihr_position_grade.is_deleted              IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_stg_ihr_position_grade_batch
    ON stg_ihr_position_grade(etl_batch_no);

-- ---------- 2. ods_ihr_position_grade 规范化层：字段清洗 + 行级幂等 ----------
CREATE TABLE IF NOT EXISTS ods_ihr_position_grade (
    id                      BIGINT       NOT NULL,          -- 内部主键（雪花生成）
    ihr_position_grade_uuid VARCHAR(64)  NOT NULL,          -- iHR 职级 UUID（业务主键，UNIQUE）
    company_id              VARCHAR(64),                    -- 公司 ID（String UUID）
    position_grade_num      INTEGER,                        -- 职级级别（排序依据）
    position_grade_name     VARCHAR(64),                    -- 职级名称（iHR 最大长度40，放宽存储）
    grade_group_id          VARCHAR(64),                    -- 职级分组 ID（iHR 最大长度40）
    grade_group_name        VARCHAR(128),                   -- 职级分组名称
    job_category_id         VARCHAR(64),                    -- 职务分类 ID（iHR 已废弃，仅贴源留底）
    job_category_name       VARCHAR(64),                    -- 职务分类名称（iHR 已废弃，仅贴源留底；iHR 最大长度40）
    created_date            VARCHAR(32),                    -- iHR 创建时间（原始毫秒时间戳字符串）
    row_hash                VARCHAR(64)  NOT NULL,          -- 变更检测哈希（SHA-256，未变则幂等短路）
    ver_no                  INT          NOT NULL DEFAULT 1,-- 数据版本号（每次内容变更 +1）
    dq_flag                 SMALLINT     NOT NULL DEFAULT 0,-- 数据质量标记：0-正常 1-存在质量问题
    created_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted              SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_ods_ihr_position_grade PRIMARY KEY (id),
    CONSTRAINT uk_ods_ihr_position_grade_uuid UNIQUE (ihr_position_grade_uuid)
);

COMMENT ON TABLE  ods_ihr_position_grade                         IS 'iHR职级规范化表';
COMMENT ON COLUMN ods_ihr_position_grade.id                      IS '内部主键';
COMMENT ON COLUMN ods_ihr_position_grade.ihr_position_grade_uuid IS 'iHR职级ID';
COMMENT ON COLUMN ods_ihr_position_grade.company_id              IS '公司ID';
COMMENT ON COLUMN ods_ihr_position_grade.position_grade_num      IS '职级级别';
COMMENT ON COLUMN ods_ihr_position_grade.position_grade_name     IS '职级名称';
COMMENT ON COLUMN ods_ihr_position_grade.grade_group_id          IS '职级分组ID';
COMMENT ON COLUMN ods_ihr_position_grade.grade_group_name        IS '职级分组名称';
COMMENT ON COLUMN ods_ihr_position_grade.job_category_id         IS '职务分类ID（iHR已废弃字段）';
COMMENT ON COLUMN ods_ihr_position_grade.job_category_name       IS '职务分类名称（iHR已废弃字段）';
COMMENT ON COLUMN ods_ihr_position_grade.created_date            IS 'iHR创建时间';
COMMENT ON COLUMN ods_ihr_position_grade.row_hash                IS '变更检测哈希';
COMMENT ON COLUMN ods_ihr_position_grade.ver_no                  IS '数据版本号';
COMMENT ON COLUMN ods_ihr_position_grade.dq_flag                 IS '数据质量标记：0-正常 1-存在质量问题';
COMMENT ON COLUMN ods_ihr_position_grade.created_at              IS '记录创建时间';
COMMENT ON COLUMN ods_ihr_position_grade.updated_at              IS '记录更新时间';
COMMENT ON COLUMN ods_ihr_position_grade.is_deleted              IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_ods_ihr_position_grade_num
    ON ods_ihr_position_grade(position_grade_num);

CREATE INDEX IF NOT EXISTS idx_ods_ihr_position_grade_group
    ON ods_ihr_position_grade(grade_group_id);

-- ---------- 3. mdm_position_grade 主数据层：职级主档 ----------
CREATE TABLE IF NOT EXISTS mdm_position_grade (
    id               BIGINT       NOT NULL,                 -- 内部主键（雪花生成）
    grade_num        INTEGER,                               -- 职级级别（取 iHR positionGradeNum，排序依据）
    grade_name       VARCHAR(64)  NOT NULL,                 -- 职级名称（取 iHR positionGradeName）
    grade_group_id   VARCHAR(64),                           -- 职级分组 ID（取 iHR gradeGroupId）
    grade_group_name VARCHAR(128),                          -- 职级分组名称（取 iHR gradeGroupName）
    grade_state      VARCHAR(16)  NOT NULL DEFAULT 'ENABLE',-- 职级状态：ENABLE-启用 / DISABLE-停用
    src_sys_code     VARCHAR(32)  NOT NULL,                 -- 首次建档来源系统：IHR
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted       SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_position_grade PRIMARY KEY (id)
);

COMMENT ON TABLE  mdm_position_grade                  IS '职级主数据主档表';
COMMENT ON COLUMN mdm_position_grade.id               IS '内部主键';
COMMENT ON COLUMN mdm_position_grade.grade_num        IS '职级级别';
COMMENT ON COLUMN mdm_position_grade.grade_name       IS '职级名称';
COMMENT ON COLUMN mdm_position_grade.grade_group_id   IS '职级分组ID';
COMMENT ON COLUMN mdm_position_grade.grade_group_name IS '职级分组名称';
COMMENT ON COLUMN mdm_position_grade.grade_state      IS '职级状态：ENABLE-启用 DISABLE-停用';
COMMENT ON COLUMN mdm_position_grade.src_sys_code     IS '首次建档来源系统：IHR';
COMMENT ON COLUMN mdm_position_grade.created_at       IS '记录创建时间';
COMMENT ON COLUMN mdm_position_grade.updated_at       IS '记录更新时间';
COMMENT ON COLUMN mdm_position_grade.is_deleted       IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_position_grade_group
    ON mdm_position_grade(grade_group_id);

-- ---------- 4. mdm_position_grade_event 事件层：职级变更事件 ----------
CREATE TABLE IF NOT EXISTS mdm_position_grade_event (
    id                  BIGINT       NOT NULL,              -- 内部主键（雪花生成）
    event_id            VARCHAR(64)  NOT NULL,              -- 事件幂等键 SHA-256(uuid:eventType:rowHash)（UNIQUE）
    event_type          VARCHAR(32)  NOT NULL,              -- 事件类型：CREATE-新建 UPDATE-更新 DISABLE-停用
    change_level        VARCHAR(16)  NOT NULL,              -- 变更级别：HIGH-新建/停用 NORMAL-更新
    position_grade_id   BIGINT,                             -- 关联 mdm_position_grade.id
    position_grade_name VARCHAR(64),                        -- 事件发生时职级名称（快照）
    payload             JSONB,                              -- 事件明细 JSON（gradeId/gradeUuid/gradeName/etlBatchNo）
    etl_batch_no        VARCHAR(64),                        -- 产生本事件的 ETL 批次号
    status              VARCHAR(16)  NOT NULL DEFAULT 'PENDING', -- 处理状态：PENDING-待消费
    created_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted          SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_position_grade_event PRIMARY KEY (id),
    CONSTRAINT uk_mdm_position_grade_event_id UNIQUE (event_id)
);

COMMENT ON TABLE  mdm_position_grade_event                     IS '职级主数据变更事件表';
COMMENT ON COLUMN mdm_position_grade_event.id                  IS '内部主键';
COMMENT ON COLUMN mdm_position_grade_event.event_id            IS '事件幂等键SHA-256';
COMMENT ON COLUMN mdm_position_grade_event.event_type          IS '事件类型：CREATE-新建 UPDATE-更新 DISABLE-停用';
COMMENT ON COLUMN mdm_position_grade_event.change_level        IS '变更级别：HIGH-新建/停用 NORMAL-更新';
COMMENT ON COLUMN mdm_position_grade_event.position_grade_id   IS '关联mdm_position_grade.id';
COMMENT ON COLUMN mdm_position_grade_event.position_grade_name IS '事件发生时职级名称快照';
COMMENT ON COLUMN mdm_position_grade_event.payload             IS '事件明细JSON';
COMMENT ON COLUMN mdm_position_grade_event.etl_batch_no        IS '产生本事件的ETL批次号';
COMMENT ON COLUMN mdm_position_grade_event.status              IS '处理状态：PENDING-待消费';
COMMENT ON COLUMN mdm_position_grade_event.created_at          IS '记录创建时间';
COMMENT ON COLUMN mdm_position_grade_event.updated_at          IS '记录更新时间';
COMMENT ON COLUMN mdm_position_grade_event.is_deleted          IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_position_grade_event_status
    ON mdm_position_grade_event(status) WHERE is_deleted = 0;

CREATE INDEX IF NOT EXISTS idx_mdm_position_grade_event_grade_id
    ON mdm_position_grade_event(position_grade_id);

-- ---------- 5. mdm_position_grade_src_ref 主数据层：职级来源映射 ----------
CREATE TABLE IF NOT EXISTS mdm_position_grade_src_ref (
    id                BIGINT       NOT NULL,                -- 内部主键（雪花生成）
    position_grade_id BIGINT       NOT NULL,                -- 关联 mdm_position_grade.id
    src_sys_code      VARCHAR(32)  NOT NULL,                -- 来源系统编码：IHR / WECOM / OA 等
    src_entity_type   VARCHAR(32)  NOT NULL,                -- 源系统实体类型：POSITION_GRADE
    src_entity_id     VARCHAR(128) NOT NULL,                -- 源系统实体 ID（iHR 职级 uuid）
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted        SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_position_grade_src_ref PRIMARY KEY (id),
    CONSTRAINT uk_mdm_position_grade_src_ref_entity UNIQUE (src_sys_code, src_entity_type, src_entity_id),
    CONSTRAINT fk_mdm_position_grade_src_ref_grade FOREIGN KEY (position_grade_id) REFERENCES mdm_position_grade (id)
);

COMMENT ON TABLE  mdm_position_grade_src_ref                   IS '职级主数据多源映射表';
COMMENT ON COLUMN mdm_position_grade_src_ref.id                IS '内部主键';
COMMENT ON COLUMN mdm_position_grade_src_ref.position_grade_id IS '关联mdm_position_grade.id';
COMMENT ON COLUMN mdm_position_grade_src_ref.src_sys_code      IS '来源系统编码：IHR / WECOM / OA 等';
COMMENT ON COLUMN mdm_position_grade_src_ref.src_entity_type   IS '源系统实体类型：POSITION_GRADE';
COMMENT ON COLUMN mdm_position_grade_src_ref.src_entity_id     IS '源系统实体ID（iHR职级uuid）';
COMMENT ON COLUMN mdm_position_grade_src_ref.created_at        IS '记录创建时间';
COMMENT ON COLUMN mdm_position_grade_src_ref.updated_at        IS '记录更新时间';
COMMENT ON COLUMN mdm_position_grade_src_ref.is_deleted        IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_position_grade_src_ref_grade_id
    ON mdm_position_grade_src_ref(position_grade_id);
