-- =============================================
-- V62: 职务主数据治理（MDM）iHR 职务同步 5 张表
--   链路: stg_ihr_job_title(贴源) → ods_ihr_job_title(规范化)
--         → mdm_job_title(职务主档) + mdm_job_title_event(事件)
--         + mdm_job_title_src_ref(来源映射)
--   表前缀 stg_/ods_/mdm_ 为 MDM 数据治理专用（与 V61 职级同约定）
--   数据来源: ORG_JOB_TITLE_LIST_PATH 职务清单（无请求参数、无分页，一次返回全量）
--   说明: 职务响应中的 positonGradeList（原文拼写缺 i）不建子表，
--         原文仅保留在贴源层 raw_json；主档仅冗余职级上下限 ID/名称
-- =============================================

-- ---------- 1. stg_ihr_job_title 贴源层：iHR 原始报文 ----------
CREATE TABLE IF NOT EXISTS stg_ihr_job_title (
    id                 BIGINT       NOT NULL,          -- 内部主键（MyBatis-Plus 雪花生成）
    etl_batch_no       VARCHAR(64)  NOT NULL,          -- ETL 批次号（每轮拉取生成，JOBTITLE+yyyyMMddHHmmssSSS）
    ihr_job_title_uuid VARCHAR(64)  NOT NULL,          -- iHR 职务 UUID（业务唯一标识）
    raw_json           JSONB,                          -- iHR 原始响应报文（含未映射字段与 positonGradeList，贴源留底）
    http_status        SMALLINT,                       -- 拉取时 HTTP 状态码（成功路径恒 200）
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted         SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_stg_ihr_job_title PRIMARY KEY (id),
    CONSTRAINT uk_stg_ihr_job_title_batch_uuid UNIQUE (etl_batch_no, ihr_job_title_uuid)
);

COMMENT ON TABLE  stg_ihr_job_title                 IS 'iHR职务贴源表';
COMMENT ON COLUMN stg_ihr_job_title.id              IS '内部主键';
COMMENT ON COLUMN stg_ihr_job_title.etl_batch_no    IS 'ETL批次号';
COMMENT ON COLUMN stg_ihr_job_title.ihr_job_title_uuid IS 'iHR职务UUID';
COMMENT ON COLUMN stg_ihr_job_title.raw_json        IS 'iHR原始响应报文';
COMMENT ON COLUMN stg_ihr_job_title.http_status     IS '拉取时HTTP状态码';
COMMENT ON COLUMN stg_ihr_job_title.created_at      IS '记录创建时间';
COMMENT ON COLUMN stg_ihr_job_title.updated_at      IS '记录更新时间';
COMMENT ON COLUMN stg_ihr_job_title.is_deleted      IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_stg_ihr_job_title_batch
    ON stg_ihr_job_title(etl_batch_no);

-- ---------- 2. ods_ihr_job_title 规范化层：字段清洗 + 行级幂等 ----------
CREATE TABLE IF NOT EXISTS ods_ihr_job_title (
    id                       BIGINT       NOT NULL,          -- 内部主键（雪花生成）
    ihr_job_title_uuid       VARCHAR(64)  NOT NULL,          -- iHR 职务 UUID（业务主键，UNIQUE）
    company_id               VARCHAR(64),                    -- 公司 ID（String UUID）
    job_title_name           VARCHAR(128),                   -- 职务名称（iHR 最大长度40，放宽存储）
    abbreviation             VARCHAR(64),                    -- 职务简称（iHR 最大长度30）
    job_title_code           VARCHAR(64),                    -- 职务编码（iHR 最大长度40）
    job_category_id          VARCHAR(64),                    -- 职务分类 ID
    job_category_name        VARCHAR(128),                   -- 职务分类名称（iHR 最大长度40）
    job_category_code        VARCHAR(128),                   -- 职务分类编码（iHR 最大长度40，可能含空格）
    max_position_grade_id    VARCHAR(64),                    -- 最高职级 ID（iHR 最大长度40）
    max_position_grade_name  VARCHAR(128),                   -- 最高职级名称（iHR 最大长度40）
    min_position_grade_id    VARCHAR(64),                    -- 最低职级 ID（iHR 最大长度40）
    min_position_grade_name  VARCHAR(128),                   -- 最低职级名称（iHR 最大长度40）
    effective_date           VARCHAR(32),                    -- 生效日期（原文示例 2024-04-04）
    position_salary_grade    VARCHAR(64),                    -- 职务薪酬等级（原文示例 1000，字符串）
    description              TEXT,                           -- 职务描述
    created_date             VARCHAR(32),                    -- iHR 创建时间（原始毫秒时间戳字符串）
    update_date              VARCHAR(32),                    -- iHR 更新时间（原始毫秒时间戳字符串）
    row_hash                 VARCHAR(64)  NOT NULL,          -- 变更检测哈希（SHA-256，未变则幂等短路）
    ver_no                   INT          NOT NULL DEFAULT 1,-- 数据版本号（每次内容变更 +1）
    created_at               TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at               TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted               SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_ods_ihr_job_title PRIMARY KEY (id),
    CONSTRAINT uk_ods_ihr_job_title_uuid UNIQUE (ihr_job_title_uuid)
);

COMMENT ON TABLE  ods_ihr_job_title                          IS 'iHR职务规范化表';
COMMENT ON COLUMN ods_ihr_job_title.id                       IS '内部主键';
COMMENT ON COLUMN ods_ihr_job_title.ihr_job_title_uuid       IS 'iHR职务ID';
COMMENT ON COLUMN ods_ihr_job_title.company_id               IS '公司ID';
COMMENT ON COLUMN ods_ihr_job_title.job_title_name           IS '职务名称';
COMMENT ON COLUMN ods_ihr_job_title.abbreviation             IS '职务简称';
COMMENT ON COLUMN ods_ihr_job_title.job_title_code           IS '职务编码';
COMMENT ON COLUMN ods_ihr_job_title.job_category_id          IS '职务分类ID';
COMMENT ON COLUMN ods_ihr_job_title.job_category_name        IS '职务分类名称';
COMMENT ON COLUMN ods_ihr_job_title.job_category_code        IS '职务分类编码';
COMMENT ON COLUMN ods_ihr_job_title.max_position_grade_id    IS '最高职级ID';
COMMENT ON COLUMN ods_ihr_job_title.max_position_grade_name  IS '最高职级名称';
COMMENT ON COLUMN ods_ihr_job_title.min_position_grade_id    IS '最低职级ID';
COMMENT ON COLUMN ods_ihr_job_title.min_position_grade_name  IS '最低职级名称';
COMMENT ON COLUMN ods_ihr_job_title.effective_date           IS '生效日期';
COMMENT ON COLUMN ods_ihr_job_title.position_salary_grade    IS '职务薪酬等级';
COMMENT ON COLUMN ods_ihr_job_title.description              IS '职务描述';
COMMENT ON COLUMN ods_ihr_job_title.created_date             IS 'iHR创建时间';
COMMENT ON COLUMN ods_ihr_job_title.update_date              IS 'iHR更新时间';
COMMENT ON COLUMN ods_ihr_job_title.row_hash                 IS '变更检测哈希';
COMMENT ON COLUMN ods_ihr_job_title.ver_no                   IS '数据版本号';
COMMENT ON COLUMN ods_ihr_job_title.created_at               IS '记录创建时间';
COMMENT ON COLUMN ods_ihr_job_title.updated_at               IS '记录更新时间';
COMMENT ON COLUMN ods_ihr_job_title.is_deleted               IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_ods_ihr_job_title_code
    ON ods_ihr_job_title(job_title_code);

CREATE INDEX IF NOT EXISTS idx_ods_ihr_job_title_category
    ON ods_ihr_job_title(job_category_id);

-- ---------- 3. mdm_job_title 主数据层：职务主档 ----------
CREATE TABLE IF NOT EXISTS mdm_job_title (
    id                       BIGINT       NOT NULL,          -- 内部主键（雪花生成）
    job_title_name           VARCHAR(128),                   -- 职务名称
    abbreviation             VARCHAR(64),                    -- 职务简称
    job_title_code           VARCHAR(64),                    -- 职务编码
    job_category_id          VARCHAR(64),                    -- 职务分类 ID
    job_category_name        VARCHAR(128),                   -- 职务分类名称
    job_category_code        VARCHAR(128),                   -- 职务分类编码
    max_position_grade_id    VARCHAR(64),                    -- 最高职级 ID
    max_position_grade_name  VARCHAR(128),                   -- 最高职级名称
    min_position_grade_id    VARCHAR(64),                    -- 最低职级 ID
    min_position_grade_name  VARCHAR(128),                   -- 最低职级名称
    effective_date           VARCHAR(32),                    -- 生效日期
    position_salary_grade    VARCHAR(64),                    -- 职务薪酬等级
    description              TEXT,                           -- 职务描述
    job_title_state          VARCHAR(16)  NOT NULL DEFAULT 'ENABLE', -- 职务状态：ENABLE-启用 DISABLE-停用
    src_sys_code             VARCHAR(32),                    -- 首次建档来源系统：IHR
    created_at               TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at               TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted               SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_job_title PRIMARY KEY (id)
);

COMMENT ON TABLE  mdm_job_title                          IS '职务主数据主档表';
COMMENT ON COLUMN mdm_job_title.id                       IS '内部主键';
COMMENT ON COLUMN mdm_job_title.job_title_name           IS '职务名称';
COMMENT ON COLUMN mdm_job_title.abbreviation             IS '职务简称';
COMMENT ON COLUMN mdm_job_title.job_title_code           IS '职务编码';
COMMENT ON COLUMN mdm_job_title.job_category_id          IS '职务分类ID';
COMMENT ON COLUMN mdm_job_title.job_category_name        IS '职务分类名称';
COMMENT ON COLUMN mdm_job_title.job_category_code        IS '职务分类编码';
COMMENT ON COLUMN mdm_job_title.max_position_grade_id    IS '最高职级ID';
COMMENT ON COLUMN mdm_job_title.max_position_grade_name  IS '最高职级名称';
COMMENT ON COLUMN mdm_job_title.min_position_grade_id    IS '最低职级ID';
COMMENT ON COLUMN mdm_job_title.min_position_grade_name  IS '最低职级名称';
COMMENT ON COLUMN mdm_job_title.effective_date           IS '生效日期';
COMMENT ON COLUMN mdm_job_title.position_salary_grade    IS '职务薪酬等级';
COMMENT ON COLUMN mdm_job_title.description              IS '职务描述';
COMMENT ON COLUMN mdm_job_title.job_title_state          IS '职务状态：ENABLE-启用 DISABLE-停用';
COMMENT ON COLUMN mdm_job_title.src_sys_code             IS '首次建档来源系统：IHR';
COMMENT ON COLUMN mdm_job_title.created_at               IS '记录创建时间';
COMMENT ON COLUMN mdm_job_title.updated_at               IS '记录更新时间';
COMMENT ON COLUMN mdm_job_title.is_deleted               IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_job_title_code
    ON mdm_job_title(job_title_code);

CREATE INDEX IF NOT EXISTS idx_mdm_job_title_category
    ON mdm_job_title(job_category_id);

-- ---------- 4. mdm_job_title_event 事件层：职务变更事件 ----------
CREATE TABLE IF NOT EXISTS mdm_job_title_event (
    id              BIGINT       NOT NULL,              -- 内部主键（雪花生成）
    event_id        VARCHAR(64)  NOT NULL,              -- 事件幂等键 SHA-256(uuid:eventType:rowHash)（UNIQUE）
    event_type      VARCHAR(32)  NOT NULL,              -- 事件类型：CREATE-新建 UPDATE-更新 DISABLE-停用
    change_level    VARCHAR(16)  NOT NULL,              -- 变更级别：HIGH-新建/停用 NORMAL-更新
    job_title_id    BIGINT,                             -- 关联 mdm_job_title.id
    job_title_name  VARCHAR(128),                       -- 事件发生时职务名称（快照）
    payload         JSONB,                              -- 事件明细 JSON（jobTitleId/jobTitleUuid/jobTitleName/etlBatchNo）
    etl_batch_no    VARCHAR(64),                        -- 产生本事件的 ETL 批次号
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING', -- 处理状态：PENDING-待消费
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted      SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_job_title_event PRIMARY KEY (id),
    CONSTRAINT uk_mdm_job_title_event_id UNIQUE (event_id)
);

COMMENT ON TABLE  mdm_job_title_event                IS '职务主数据变更事件表';
COMMENT ON COLUMN mdm_job_title_event.id             IS '内部主键';
COMMENT ON COLUMN mdm_job_title_event.event_id       IS '事件幂等键SHA-256';
COMMENT ON COLUMN mdm_job_title_event.event_type     IS '事件类型：CREATE-新建 UPDATE-更新 DISABLE-停用';
COMMENT ON COLUMN mdm_job_title_event.change_level   IS '变更级别：HIGH-新建/停用 NORMAL-更新';
COMMENT ON COLUMN mdm_job_title_event.job_title_id   IS '关联mdm_job_title.id';
COMMENT ON COLUMN mdm_job_title_event.job_title_name IS '事件发生时职务名称快照';
COMMENT ON COLUMN mdm_job_title_event.payload        IS '事件明细JSON';
COMMENT ON COLUMN mdm_job_title_event.etl_batch_no   IS '产生本事件的ETL批次号';
COMMENT ON COLUMN mdm_job_title_event.status         IS '处理状态：PENDING-待消费';
COMMENT ON COLUMN mdm_job_title_event.created_at     IS '记录创建时间';
COMMENT ON COLUMN mdm_job_title_event.updated_at     IS '记录更新时间';
COMMENT ON COLUMN mdm_job_title_event.is_deleted     IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_job_title_event_status
    ON mdm_job_title_event(status) WHERE is_deleted = 0;

CREATE INDEX IF NOT EXISTS idx_mdm_job_title_event_job_title_id
    ON mdm_job_title_event(job_title_id);

-- ---------- 5. mdm_job_title_src_ref 主数据层：职务来源映射 ----------
CREATE TABLE IF NOT EXISTS mdm_job_title_src_ref (
    id              BIGINT       NOT NULL,                -- 内部主键（雪花生成）
    job_title_id    BIGINT       NOT NULL,                -- 关联 mdm_job_title.id
    src_sys_code    VARCHAR(32)  NOT NULL,                -- 来源系统编码：IHR / WECOM / OA 等
    src_entity_type VARCHAR(32)  NOT NULL,                -- 源系统实体类型：JOB_TITLE
    src_entity_id   VARCHAR(128) NOT NULL,                -- 源系统实体 ID（iHR 职务 uuid）
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted      SMALLINT     NOT NULL DEFAULT 0,

    CONSTRAINT pk_mdm_job_title_src_ref PRIMARY KEY (id),
    CONSTRAINT uk_mdm_job_title_src_ref_entity UNIQUE (src_sys_code, src_entity_type, src_entity_id),
    CONSTRAINT fk_mdm_job_title_src_ref_job_title FOREIGN KEY (job_title_id) REFERENCES mdm_job_title (id)
);

COMMENT ON TABLE  mdm_job_title_src_ref                 IS '职务主数据多源映射表';
COMMENT ON COLUMN mdm_job_title_src_ref.id              IS '内部主键';
COMMENT ON COLUMN mdm_job_title_src_ref.job_title_id    IS '关联mdm_job_title.id';
COMMENT ON COLUMN mdm_job_title_src_ref.src_sys_code    IS '来源系统编码：IHR / WECOM / OA 等';
COMMENT ON COLUMN mdm_job_title_src_ref.src_entity_type IS '源系统实体类型：JOB_TITLE';
COMMENT ON COLUMN mdm_job_title_src_ref.src_entity_id   IS '源系统实体ID（iHR职务uuid）';
COMMENT ON COLUMN mdm_job_title_src_ref.created_at      IS '记录创建时间';
COMMENT ON COLUMN mdm_job_title_src_ref.updated_at      IS '记录更新时间';
COMMENT ON COLUMN mdm_job_title_src_ref.is_deleted      IS '逻辑删除：0-正常 1-删除';

CREATE INDEX IF NOT EXISTS idx_mdm_job_title_src_ref_job_title_id
    ON mdm_job_title_src_ref(job_title_id);
