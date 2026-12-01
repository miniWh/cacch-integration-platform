# REQ-MOKA-002 Moka 待入职候选人同步 iHR

> 版本：v3.0（as-built） · 日期：2026-12-01 · 作者：hongfu_zhou@cacch.com · 状态：done

---

## 1. 基本信息

| 项目 | 内容 |
|------|------|
| 需求编号 | REQ-MOKA-002 |
| 需求标题 | Moka 待入职候选人同步至 iHR 待入职（快照 + 补全 + 推送 + 薪资补数） |
| 需求类型 | integration |
| 所属系统 | Moka HR SaaS（源）/ iHR 开放平台（目标） |
| 状态 | done |
| 提出人 | 陈希娴 |
| 提出日期 | 2026-10-12 |
| 负责人 | hongfu_zhou@cacch.com |
| 关联文档 | [REQ-MOKA-001 iHR人员信息同步Moka](./REQ-MOKA-001-iHR人员信息同步Moka.md)、[API-IHR-MOKA-ENTRY-EXTENSION](../../../requirements/moka/integration/API-IHR-MOKA-ENTRY-EXTENSION.md) |

---

## 2. 需求背景与目标

Moka ATS 中的候选人进入「待入职」阶段后，需要由 iHR 侧创建对应的待入职档案，用于后续入职办理、花名册建档。

Moka 的待入职列表接口（`list_by_condition`）**不返回部门编码、入职日期、薪资**等关键字段，无法直接映射 iHR 必填项。因此本需求采用「**先落本地快照，再分批补全，最后推送**」的解耦方案：

1. Moka 数据先落地到集成平台本地库，形成可追溯、可重放的快照；
2. 通过 Moka 职位详情、Offer 扩展、EHR v2 登记表等接口补全缺失字段；
3. 由独立接口逐条推送 iHR，推送结果独立落库，支持失败重试；
4. 提供历史薪资补数接口，修复早期未落薪资的记录。

**目标**：待入职候选人从 Moka 到 iHR 的全链路可自动执行、幂等可重跑、单条失败不影响整批、过程可追溯。

**非目标**：
- 不做 Moka 侧状态回写（iHR 结果不回传 Moka）；
- 不做历史脏数据清洗（由上线前统一处理，不在功能代码中内嵌清洗逻辑）；
- 不做多目标系统的并行推送（状态表已预留扩展位，本期只推 iHR）。

---

## 3. 业务范围与角色

| 角色 | 职责 |
|------|------|
| 招聘/HR 运营 | 在 Moka 中维护候选人、职位、Offer 信息 |
| 集成平台运维 | 按约定顺序触发同步、推送、补数接口，并查看返回统计与同步状态 |
| iHR 系统 | 接收「新增待入职-简略」请求，创建待入职档案；提供花名册查询与更新能力 |

涉及接口（均在 `cacch-integration-web` 模块 `MokaEntryCandidateController`）：

| 序号 | 接口 | 用途 |
|------|------|------|
| 1 | `POST /api/v1/moka/entry-candidates/sync` | Moka → 本地快照 + 字段补全（Step 1a~1d） |
| 2 | `POST /api/v1/moka/entry-candidates/push-ihr` | 本地快照 → iHR 新增待入职 |
| 3 | `POST /api/v1/moka/entry-candidates/offer-salary-backfill` | 历史薪资（`salary_number`）补数 |

> 三个接口均为运维手动触发的 POST 端点，无页面交互，返回统一 `Result<T>` 包装。

---

## 4. 数据与状态定义

### 4.1 本地数据表

| 表名 | 层级 | 说明 |
|------|------|------|
| `t_integration_moka_entry_application` | 主表（application_id 唯一） | 申请/职位/流程/阶段字段 + 补全字段（部门编码、入职日期、薪资、Offer 信息） |
| `t_integration_moka_entry_candidate_base` | 子表 1:1 | 候选人基础信息、联系方式、紧急联系人 |
| `t_integration_moka_entry_graduate_school` | 子表 1:1 | 毕业院校、学历 |
| `t_integration_moka_entry_citizen` | 子表 1:1 | 证件信息 |
| `t_integration_moka_entry_education` | 子表 1:N | 教育经历（EHR v2 解析结果） |
| `t_integration_moka_entry_sync` | 状态表 1:1 | iHR 同步状态、entryId、失败原因、同步时间 |
| `t_integration_ihr_department` | 外部映射表（iHR 部门） | 推送时按 `department_code` 匹配 `ihr_dept_id` |

Flyway 脚本：`V26`（建 5 表）、`V27`（归档字段等调整）、`V32`（新增 `salary_number`）、`V46`（紧急联系人 4 列 + 教育经历表）。

### 4.2 同步状态枚举 `MokaEntrySyncStatusEnum`

| 状态 | 含义 | 进入条件 |
|------|------|----------|
| `PENDING` | 待推送 | Step 1a 快照入库时初始化 |
| `SUCCESS` | 推送成功 | iHR 返回成功，落 `ihr_entry_id` |
| `FAILED` | 推送失败 | iHR 业务码非成功 / 鉴权或 HTTP 异常 |
| `SKIPPED` | 前置校验不通过而跳过 | 姓名、手机号、入职日期、iHR 部门 ID 缺失 |

**状态流转**：

```
           Step 1a 入库
                │
                ▼
            ┌─────────┐
            │ PENDING │
            └────┬────┘
                 │ push-ihr
      ┌──────────┼───────────┐
      ▼          ▼           ▼
  ┌────────┐ ┌────────┐ ┌─────────┐
  │SUCCESS │ │ FAILED │ │ SKIPPED │
  └────────┘ └───┬────┘ └────┬────┘
                 │           │
                 └─────┬─────┘
                       ▼
            默认状态下再次推送（可重试）
```

**关键规则**：`sync` 重复执行时，主表与子表业务字段会被最新 Moka 数据覆盖并刷新 `sync_batch`，但**状态表的 `ON CONFLICT` 只更新 `updated_at`，不会把 `SUCCESS` 重置为 `PENDING`**。即已成功推送的记录不会因再次同步而重复推送。

---

## 5. 业务流程总览

```
┌────────────────────────────────────────────────────────────────────┐
│ 接口一 POST /sync（Moka → 本地快照 + 补全）                          │
│                                                                    │
│  Step 1a  分页拉取 Moka list_by_condition                           │
│           pipelineIds=[163155,163156] stageIds=[226137] limit=20   │
│           → 5 表幂等 upsert，状态初始化 PENDING                      │
│                                                                    │
│  Step 1b  按 jobId 去重查职位详情 → 回写 moka_department_code        │
│                                                                    │
│  Step 1c  按 applicationId 批量查 Offer 扩展                        │
│           → 回写 check_in_date / salary_number /                    │
│             offer_department_code / offer_department_name /        │
│             offer_status                                           │
│                                                                    │
│  Step 1d  按 applicationId 批量查 EHR v2 登记表                     │
│           → 紧急联系人回写 candidate_base                           │
│           → 教育经历先删后插 education                              │
└────────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌────────────────────────────────────────────────────────────────────┐
│ 接口二 POST /push-ihr（本地快照 → iHR 新增待入职）                    │
│                                                                    │
│  读取 PENDING/FAILED/SKIPPED（可入参覆盖）                          │
│  → 4 表 JOIN + t_integration_ihr_department 匹配部门                │
│  → 逐条前置校验（姓名/手机号/入职日期/部门）                         │
│  → 字段映射 → 调 iHR entryForms/create                             │
│  → 成功后尝试回写紧急联系人与教育经历到花名册                        │
│  → 逐条更新同步状态（SUCCESS/FAILED/SKIPPED）                       │
└────────────────────────────────────────────────────────────────────┘

┌────────────────────────────────────────────────────────────────────┐
│ 接口三 POST /offer-salary-backfill（历史薪资补数）                   │
│                                                                    │
│  定位 salary_number 为空且已有 Offer 数据的记录                     │
│  → 批量查 Offer 扩展 → 回写 5 个 Offer 字段                         │
│  不依赖 /sync 的拉取范围，可随时独立执行                             │
└────────────────────────────────────────────────────────────────────┘
```

**执行顺序**：必须先 `/sync` 建快照，再 `/push-ihr`；`/offer-salary-backfill` 针对已存在的快照记录，可在 `/sync` 之后任意时刻执行，也可反复执行。

---

## 6. 接口一：`POST /api/v1/moka/entry-candidates/sync`

### 6.1 接口契约

| 项目 | 内容 |
|------|------|
| 方法/路由 | `POST /api/v1/moka/entry-candidates/sync` |
| 入参 | 无 |
| 出参 | `Result<MokaEntrySyncResult>` |

`MokaEntrySyncResult` 字段：

| 字段 | 含义 |
|------|------|
| `step1aTotal` | Step 1a 成功入库（upsert）的申请数 |
| `step1bDepartmentCodeUpdated` | Step 1b 回写部门编码的申请数 |
| `step1cOfferFieldsUpdated` | Step 1c 回写 Offer 字段的申请数 |
| `step1dEmergencyContactUpdated` | Step 1d 紧急联系人回写的申请数 |
| `step1dEducationRows` | Step 1d 写入的教育经历行数 |

### 6.2 Step 1a 快照入库

- 批次号格式：`MOKA_ENTRY_yyyyMMddHHmmss`，写入主表 `sync_batch` 便于追溯。
- 拉取参数固定：`pipelineIds=[163155,163156]`、`stageIds=[226137]`、`limit=20`，不传 `archived`（Moka 默认返回未归档）。
- 翻页：以响应中的 `data.next` 游标循环拉取，直到为空。
- 落库：按 `application_id` 幂等 `INSERT ... ON CONFLICT (application_id) DO UPDATE`，共 5 张表（主表 + 3 子表 + 状态表）。
- `applicationId` 为空的记录直接跳过并记录 INFO 日志。
- 事务：Service 层统一事务（`REQUIRED`、`timeout=120s`、`rollbackFor=Exception`），Manager 层不另包事务。
- 若拉取结果为空，`sync` 直接返回全 0 统计，不再执行 1b~1d。

### 6.3 Step 1b 职位部门编码补全

- 取 Step 1a 返回记录中的 `moka_job_id`，按 `hire_mode` 分组（2=校招，其余=社招）。
- `moka_job_id` 为空的记录不参与，仅记录 INFO。
- 调用 Moka 职位详情 `POST /api-platform/v1/jobs/getJobs`，取 `departmentCode`，按 `application_id` 回写主表 `moka_department_code`。

### 6.4 Step 1c Offer 扩展补全

- 收集本轮全部 `application_id`，调用 `POST /api-platform/v3/getOfferExtendInfos`（Client 内部按 100 条/批）。
- 回写主表 5 个字段：

| 主表列 | Offer 扩展来源 | 转换 |
|--------|---------------|------|
| `check_in_date` | `checkInDate`（ISO8601） | 解析为 `LocalDateTime` |
| `salary_number` | `salaryNumber` | 原样字符串，不做金额解析 |
| `offer_department_code` | `hcmDepartmentId` | `String.valueOf(...)`（HCM 部门 ID，非 Moka 部门编码） |
| `offer_department_name` | `hcmDepartmentName` | 直接映射 |
| `offer_status` | `status` | pending / accepted / rejected / invalid / expired |

- 单条查不到 Offer 扩展时只记 INFO，不更新该条。

### 6.5 Step 1d EHR v2 登记表字段落库

- 按 applicationIds 分组（20 条/批）调用 `POST /api-platform/v2/data/ehrApplications`，同时传固定 `pipelineIds` 与 `stageIds`。
- 解析结果：
  - 紧急联系人：回写 `candidate_base` 的 `emergency_contact_name / emergency_contact_relation / emergency_contact_relation_ihr / emergency_contact_phone`；
  - 教育经历：**先按 `application_id` 物理删除再插入** `t_integration_moka_entry_education`。
- 关系值未命中 iHR 映射词典时，`emergency_contact_relation_ihr` 为空并记录 Q-02 日志，不阻断。
- 本步骤只落库，不调用 iHR。

### 6.6 异常与事务

- Step 1b/1c/1d 各自 `try/catch`，某一阶段异常仅记录日志，**不中断后续阶段**，也不回滚已完成的阶段。
- 各阶段统计仍按实际成功数返回。

---

## 7. 接口二：`POST /api/v1/moka/entry-candidates/push-ihr`

### 7.1 接口契约

| 项目 | 内容 |
|------|------|
| 方法/路由 | `POST /api/v1/moka/entry-candidates/push-ihr` |
| 入参 | `status`：`List<String>`，可选，指定要推送的同步状态；`limit`：`int`，默认 50 |
| 出参 | `Result<MokaEntryPushSummary>`，字段 `total / success / failed / skipped` |

- `status` 为空时使用默认值：`PENDING`、`FAILED`、`SKIPPED`（`SKIPPED` 记录重新纳入，便于修复后重推）。
- `limit` 为单次读取上限，超出部分需再次触发。

### 7.2 取数逻辑

- 4 表 LEFT JOIN（主表、候选人基础信息、毕业院校、证件）+ 状态表。
- 部门匹配：`LEFT JOIN t_integration_ihr_department`，条件为
  `department_code = 主表.moka_department_code AND department_status = 'ENABLE' AND is_deleted = 0`。
- 仅按 `moka_department_code` 匹配；`offer_department_code` **不参与**部门匹配（当前实现）。
- 排序：`check_in_date DESC NULLS LAST`，按入职日期倒序优先处理。

### 7.3 前置校验与跳过

按以下顺序校验，任一不通过即置 `SKIPPED`，并把原因写入 `ihr_sync_message`：

| 顺序 | 校验项 | 跳过原因示例 |
|------|--------|-------------|
| 1 | 候选人姓名 | 候选人姓名缺失 |
| 2 | 手机号 | 手机号缺失 |
| 3 | 入职日期 | 入职日期缺失 |
| 4 | iHR 部门 ID | iHR部门ID缺失(moka_department_code无匹配) |

> 当前实现**不校验** Offer 审批状态；只要入职日期存在即可推送。

### 7.4 iHR 字段映射

目标接口：`POST {ihr.base-url}/openapi/thirdparty/api/staff/v1/entryForms/create`（新增待入职-简略），`Authorization: Bearer <token>`。

必填项仅 `staffName`、`mobile`、`expectEntryDate`、`departmentId`，缺失时按 7.3 节置 `SKIPPED`。全部同步字段（含紧急联系人、教育经历）与 Moka 原字段的对应关系见 **9.3 节**。

### 7.5 iHR 调用与重试

- Token：使用 iHR 开放平台令牌；HTTP 401/403 时强制刷新 token 后**重试一次**。
- 业务码非成功：抛业务异常，记录 `FAILED`。
- HTTP/网络异常：记录 `FAILED`，`ihr_sync_message` 写异常摘要。
- 单条失败**不阻断**整批，继续处理下一条。

### 7.6 成功后的扩展回写（尽力而为）

主待入职创建成功后：

1. 按手机号在 iHR 花名册（`persondetail`）中解析 `staffId`，优先在职记录；
2. 找不到 `staffId`（新员工尚未入库）→ 跳过，记录 INFO；
3. 找到则回写：紧急联系人（`updateStaffBasicInfo`）+ 逐条创建教育经历（`createStaffEducationV2`）。

**扩展回写失败不影响主状态**，主记录仍为 `SUCCESS`。

### 7.7 状态落库

| 场景 | 状态 | 落库字段 |
|------|------|----------|
| iHR 返回成功 | `SUCCESS` | `ihr_entry_id` + `ihr_sync_message='推送成功'` + `ihr_sync_time` |
| iHR 业务失败/异常 | `FAILED` | `ihr_sync_message` 存错误摘要 |
| 前置校验不通过 | `SKIPPED` | `ihr_sync_message` 存跳过原因 |

- 每条处理完立即独立更新状态，HTTP 调用不在数据库事务内。
- 无并发锁：并发调用同一批数据存在重复创建 iHR 待入职的风险（见第 12 节）。

---

## 8. 接口三：`POST /api/v1/moka/entry-candidates/offer-salary-backfill`

### 8.1 接口契约

| 项目 | 内容 |
|------|------|
| 方法/路由 | `POST /api/v1/moka/entry-candidates/offer-salary-backfill` |
| 入参 | 无 |
| 出参 | `Result<MokaOfferSalaryBackfillResult>`，字段 `missingCount`（缺口数）/ `updatedCount`（成功回写数） |

### 8.2 缺口定义

满足以下全部条件即视为缺口：

- `is_deleted = 0`；
- `salary_number IS NULL`；
- `check_in_date IS NOT NULL` **或** `offer_status IS NOT NULL`（说明该申请曾成功回写过 Offer 数据，确有 Offer，避免对无 Offer 的申请浪费 Moka 调用）。

按 `application_id ASC` 排序，保证分批稳定。

### 8.3 处理逻辑

1. 查询缺口 `application_id` 列表；为空时直接返回 `{0, 0}`。
2. 按 100 条/批调用 Offer 扩展接口获取最新数据。
3. 逐条复用 Step 1c 的回写逻辑，整体刷新 5 个 Offer 字段（`check_in_date`、`salary_number`、`offer_department_code`、`offer_department_name`、`offer_status`）。
4. `salary_number` 以 Moka 原始字符串入库，**不做金额解析、单位换算或税率计算**；`salaryType` 未落库。

### 8.4 失败与跳过

| 场景 | 行为 |
|------|------|
| 无缺口 | 返回 `{0, 0}` |
| Offer 接口调用异常 | 返回 `{缺口数, 0}`，记录 INFO |
| 单条查不到 Offer 扩展 | 跳过该条，不计入 `updatedCount` |
| UPDATE 命中 0 行 | 不计入 `updatedCount` |

### 8.5 幂等性

以 `salary_number IS NULL` 收敛：成功回写后该记录不再进入缺口集合，重复调用不会重复处理；`updatedCount` 会随缺口减少而下降。

---

## 9. 字段映射汇总（Moka → 本地 → iHR）

### 9.1 Moka `list_by_condition` → 主表/子表

| 本地列 | Moka 来源 |
|--------|-----------|
| `application_id` | `applicationId` |
| `candidate_id` | `candidateBaseInfo.candidateId` |
| `hire_mode` | `hireMode`（1 社招 / 2 校招） |
| `applied_at` / `moved_at` / `moka_created_at` / `moka_updated_at` | 毫秒时间戳 → `LocalDateTime` |
| `moka_job_id` / `moka_job_title` | `job.jobId` / `job.jobTitle` |
| `moka_pipeline_*` / `moka_stage_*` | `pipeline.*` / `stage.*` |
| `moka_owner_*` | `ownerInfo.*` |
| `archived` / `archive_reason_*` | `archived` / `archiveReasons.*` |
| `moka_name` / `moka_gender` / `moka_age` / `moka_birth_date` / `moka_nationality` / `moka_experience` / `moka_is_blacklist` | `candidateBaseInfo.*` |
| `moka_contact_phone` / `moka_contact_email` / `moka_country_calling_code` | `candidateBaseInfo.contactInfo.*` |
| `last_school` / `last_speciality` / `graduate_date` / `academic_degree` | `candidateBaseInfo.graduateSchool.*` |
| `citizen_id` / `certificate_type` / `id_card_sign_organization` / `id_card_validity` | `candidateBaseInfo.citizen.*` |

### 9.2 补全字段

| 本地列 | 补全阶段 | 来源接口 | 来源字段 |
|--------|---------|---------|---------|
| `moka_department_code` | Step 1b | `POST /api-platform/v1/jobs/getJobs` | `departmentCode` |
| `check_in_date` | Step 1c | `POST /api-platform/v3/getOfferExtendInfos` | `checkInDate` |
| `salary_number` | Step 1c / 薪资补数 | 同上 | `salaryNumber` |
| `offer_department_code` | Step 1c / 薪资补数 | 同上 | `hcmDepartmentId` |
| `offer_department_name` | Step 1c / 薪资补数 | 同上 | `hcmDepartmentName` |
| `offer_status` | Step 1c / 薪资补数 | 同上 | `status` |
| 紧急联系人 4 列 | Step 1d | `POST /api-platform/v2/data/ehrApplications` | 登记表自定义字段 |
| 教育经历 N 行 | Step 1d | 同上 | `educationInfo` + 自定义字段 |

### 9.3 iHR 同步字段 ↔ Moka 字段对应关系（全量）

iHR 侧共涉及 3 个写接口，以下按接口列出**实际会同步的字段**；未列出的 iHR 字段均不传。

#### 9.3.1 新增待入职（`POST .../entryForms/create`）

| iHR 字段 | 必填 | 本地列 | Moka 原字段 | 转换规则 |
|----------|------|--------|-------------|----------|
| `staffName` | 是 | `candidate_base.moka_name` | `candidateBaseInfo.name` | 直接映射 |
| `mobile` | 是 | `candidate_base.moka_contact_phone` | `candidateBaseInfo.contactInfo.phone` | 直接映射，日志脱敏 |
| `expectEntryDate` | 是 | `application.check_in_date` | Offer 扩展 `checkInDate`（Step 1c 补全） | 格式化为 `yyyy-MM-dd` |
| `departmentId` | 是 | `ihr_department.ihr_dept_id` | `application.moka_department_code` ← 职位详情 `departmentCode`（Step 1b 补全） | 按 `moka_department_code = department_code AND department_status='ENABLE'` 匹配 |
| `email` | 否 | `candidate_base.moka_contact_email` | `candidateBaseInfo.contactInfo.email` | 直接映射 |
| `sex` | 否 | `candidate_base.moka_gender` | `candidateBaseInfo.gender` | 1→`MALE`，2→`FEMALE`，其他不传 |
| `idCardNo` | 否 | `citizen.citizen_id` | `candidateBaseInfo.citizen.citizenId` | 直接映射，日志脱敏 |
| `staffType` | 否 | `application.hire_mode` | `application.hireMode` | 1→`FULLTIME`，2→`INTERSHIP`，其他不传 |
| `remark` | 否 | `application` 多列拼接 | `job.jobTitle` / Offer 扩展 `hcmDepartmentName` / `stage.name` | 拼接 `职位:xxx; Offer部门:xxx; 阶段:xxx` |
| `idCardType` | 否 | — | `candidateBaseInfo.citizen.certificateType` | **不映射**（Moka 与 iHR 枚举不一致，暂不传） |
| `positionId` | 否 | — | — | 不传（Moka 职位 ID 与 iHR 职位 UUID 体系不同） |
| `contractType` | 否 | — | — | 不传 |

#### 9.3.2 修改员工基础信息（紧急联系人，`PUT /openapi/thirdparty/api/v1/staff/{staffId}`）

| iHR 字段 | 必填 | 本地列 | Moka 原字段 | 转换规则 |
|----------|------|--------|-------------|----------|
| `emergencyContactName` | 否 | `candidate_base.emergency_contact_name` | EHR v2 customField `399165` | 去空格后传 |
| `emergencyContactMobile` | 否 | `candidate_base.emergency_contact_phone` | EHR v2 customField `410633` | 去空格后传，日志脱敏 |
| 自定义字段（key 由 `moka.entry-ihr.emergency-relation-field-key` 配置） | 否 | `candidate_base.emergency_contact_relation_ihr` | EHR v2 customField `412655` | Moka 关系文本 → iHR 下拉值；未命中映射时不传 |
| `mobileNo` / `staffName` / `sex` 等 | — | — | — | **不传**（传 `mobileNo` 会触发企微解绑，禁止回写） |

- 触发条件：紧急联系人姓名、电话、关系（iHR 值）三者任一非空；`staffId` 由手机号在 iHR 花名册（`persondetail`，在职优先）解析，解析不到则整体跳过。

#### 9.3.3 创建教育经历 V2（`POST /openapi/thirdparty/api/staff/v1/educations/create`）

| iHR 字段 | 必填 | 本地列 | Moka 原字段 | 转换规则 |
|----------|------|--------|-------------|----------|
| `staffId` | 是 | — | — | 由手机号在 `persondetail` 解析（非 entryId） |
| `schoolName` | 是 | `education.school` | EHR v2 `educationInfo` 学校 | 去空格 |
| `major` | 是 | `education.speciality` | EHR v2 `educationInfo` 专业 | 去空格 |
| `entryDate` | 是 | `education.start_date` | EHR v2 `educationInfo` 入学时间 | `yyyy-MM` → `yyyy-MM-dd`（补 `-01`） |
| `graduateDate` | 是 | `education.end_date` | EHR v2 `educationInfo` 毕业时间 | 同上 |
| `diplomaType` | 否 | `education.academic_degree` | EHR v2 `educationInfo` 学历 | 学历文本经 `MokaEntryAcademicDegreeMappingConstants` 映射为 iHR 枚举 |
| `flexAttributes[是否全日制 key]` | 否 | `education.is_full_time` | EHR v2 customField `399166` | 「是」→`true`，「否」→`false`，其他原样 |
| `hasGotDegree` | 否 | — | — | 不传（无来源） |

- 任必填字段（学校、专业、入学/毕业时间）为空时整条跳过，不调用 iHR。

### 9.4 Moka 字段使用盘点与可下线数据库列

> 依据：以「是否参与 iHR 同步、部门匹配或追溯」为判定标准。**本清单仅作为后续清理依据，不改变现有功能**；删除前必须评估查询依赖、索引、历史数据与下游系统，建议通过新增 Flyway 迁移删除，不改写历史脚本。

#### 9.4.1 主表 `t_integration_moka_entry_application`

| 列 | 当前用途 | 结论 |
|----|---------|------|
| `application_id` | 业务唯一键、全表关联 | 保留 |
| `candidate_id` | 无业务使用（仅索引） | 可删除 |
| `hire_mode` | `staffType` 映射 | 保留 |
| `applied_at` / `moved_at` | 未使用 | 可删除 |
| `moka_created_at` / `moka_updated_at` | 未使用 | 可删除 |
| `moka_job_id` | Step 1b 查职位详情 | 保留 |
| `moka_job_title` | `remark` 拼接 | 保留 |
| `moka_pipeline_id` / `moka_pipeline_name` | 未使用 | 可删除 |
| `moka_stage_id` / `moka_stage_type` | 未使用 | 可删除 |
| `moka_stage_name` | `remark` 拼接 | 保留 |
| `moka_owner_id` / `moka_owner_name` | 未使用 | 可删除 |
| `moka_department_code` | iHR 部门匹配 | 保留 |
| `check_in_date` | `expectEntryDate` 来源 | 保留 |
| `salary_number` | 薪资补数目标列 | 保留 |
| `offer_department_code` | 未参与匹配、未推送（值为 HCM 部门 ID） | 待确认：建议删除或重命名为 `hcm_department_id` |
| `offer_department_name` | `remark` 拼接 | 保留 |
| `offer_status` | 薪资缺口筛选条件 | 保留（或改为语义化标记列） |
| `archived` / `archive_reason_id` / `archive_reason_type` / `archive_reason_name` / `archived_at` | 未使用（阶段固定为待入职） | 可删除 |
| `sync_batch` | 同步批次追溯 | 保留 |
| `created_at` / `updated_at` / `is_deleted` | 审计与逻辑删除 | 保留 |

#### 9.4.2 其他表

| 表 | 字段 | 当前用途 | 结论 |
|----|------|---------|------|
| `candidate_base` | `moka_name` / `moka_gender` / `moka_contact_phone` / `moka_contact_email` | iHR 姓名/性别/手机/邮箱 | 保留 |
| `candidate_base` | `moka_age` / `moka_birth_date` / `moka_nationality` / `moka_experience` / `moka_candidate_created_at` / `moka_candidate_archived` / `moka_candidate_archived_at` / `moka_is_blacklist` / `moka_country_calling_code` | 未同步、未查询 | 可删除 |
| `candidate_base` | `emergency_contact_name` / `emergency_contact_phone` / `emergency_contact_relation_ihr` | 紧急联系人推送 | 保留 |
| `candidate_base` | `emergency_contact_relation`（Moka 原文） | 仅用于映射校验 | 可删除（保留 `_ihr` 值即可） |
| `graduate_school` | 整表（`last_school` / `last_speciality` / `graduate_date` / `academic_degree` / `school_city_id`） | 未参与 iHR 推送（教育经历取 `education` 表） | 待确认：如无其他查询用途可整表下线 |
| `citizen` | `citizen_id` | `idCardNo` | 保留 |
| `citizen` | `certificate_type` / `id_card_sign_organization` / `id_card_validity` | 未推送 | 可删除 |
| `education` | 全部列 | 教育经历 V2 推送 | 保留 |
| `sync` | 全部列 | 推送状态与结果 | 保留 |

> 结论：**待入职同步真正依赖的本地列约 20 个**（含 3 个补全字段、3 个紧急联系人字段与 7 个教育经历字段），其余列可在确认无查询依赖后逐步下线。字段清理须与 `DO`、`Mapper`（含 `upsert` SQL）、转换代码、索引与前端查询同步调整。

---

## 10. 业务规则与边界

| 编号 | 规则 |
|------|------|
| BR-01 | 同步范围固定为待入职流程 `[163155,163156]` + 阶段 `[226137]`，不支持页面配置。 |
| BR-02 | 以 `application_id` 为业务唯一键，全链路幂等 upsert；`application_id` 为空直接跳过。 |
| BR-03 | 重复执行 `sync` 会覆盖业务字段并刷新批次号，但不会把 `SUCCESS` 状态重置为 `PENDING`。 |
| BR-04 | `push-ihr` 默认推送 `PENDING/FAILED/SKIPPED`，不推送 `SUCCESS`；可通过 `status` 参数覆盖。 |
| BR-05 | 推送前置校验顺序固定：姓名 → 手机号 → 入职日期 → iHR 部门；不通过即 `SKIPPED` 并记录原因。 |
| BR-06 | iHR 部门匹配仅使用 `moka_department_code` 对 `t_integration_ihr_department.department_code`，且部门状态必须为 `ENABLE`。 |
| BR-07 | 当前不校验 Offer 审批状态，Offer 未审批但入职日期存在时仍会推送。 |
| BR-08 | 紧急联系人与教育经历为「成功后尽力回写」，失败不影响主状态 `SUCCESS`。 |
| BR-09 | 薪资补数范围限定为「薪资为空且已有 Offer 数据」的记录，不扫描全表。 |
| BR-10 | 薪资以 Moka 原始字符串存储，不做单位换算、精度处理与个税计算；`salaryType` 不落库。 |
| BR-11 | iHR HTTP 调用不在数据库事务内；每条状态独立更新，单条失败不影响整批。 |
| BR-12 | 无并发控制与分布式锁，禁止并发触发同一批 `push-ihr`。 |
| BR-13 | 教育经历采用「先物理删除再插入」，保证与 Moka 最新登记表一致。 |
| BR-14 | 日志中不得出现完整请求体、Token、证件号、手机号原文（按项目日志规范脱敏）。 |

---

## 11. 执行顺序、幂等与重跑

| 场景 | 行为 |
|------|------|
| 首次全量 | `/sync` → `/push-ihr`；如有历史记录缺薪资，再执行 `/offer-salary-backfill` |
| 日常增量 | 直接 `/sync`（全量拉取待入职，幂等覆盖）→ `/push-ihr` |
| 推送失败重试 | 再次 `/push-ihr`（`FAILED` 默认在范围内）；必要时显式传 `status=["FAILED"]` |
| 跳过修复后重推 | 修复 Moka 数据 → `/sync` 覆盖字段 → `/push-ihr`（`SKIPPED` 默认在范围内） |
| 已成功记录 | 不会被重复推送；如需重推须人工调整状态表 |
| 薪资补数 | 任意时刻可执行，以 `salary_number IS NULL` 收敛，天然幂等 |

---

## 12. 配置与外部依赖

### 12.1 配置项（`application.yml`）

| 配置键 | 说明 |
|--------|------|
| `moka.base-url` | Moka 开放平台地址，默认 `https://api.mokahr.com` |
| `moka.api-key` | Moka API Key（Basic Auth 用户名，环境变量注入） |
| `moka.org-id` | Moka 组织标识 |
| `moka.entry-ihr.emergency-relation-field-key` | EHR v2 紧急联系人关系字段 key |
| `moka.entry-ihr.education-full-time-flex-key` | EHR v2 是否全日制字段 key |
| `ihr.base-url` | iHR 开放平台地址 |
| `ihr.app-key` / `ihr.app-secret` | iHR 应用凭证（环境变量注入） |
| `ihr.token-source` / `ihr.esb` | iHR 令牌获取方式 |

### 12.2 外部接口清单

| 系统 | 接口 | 用途 | 阶段 |
|------|------|------|------|
| Moka | `POST /api-platform/v1/applications/list_by_condition` | 拉取待入职申请 | 1a |
| Moka | `POST /api-platform/v1/jobs/getJobs` | 职位部门编码 | 1b |
| Moka | `POST /api-platform/v3/getOfferExtendInfos` | Offer 扩展（日期/薪资/部门/状态） | 1c、薪资补数 |
| Moka | `POST /api-platform/v2/data/ehrApplications` | EHR v2 登记表（紧急联系人/教育） | 1d |
| iHR | `POST /openapi/thirdparty/api/staff/v1/entryForms/create` | 新增待入职-简略 | push |
| iHR | 花名册查询 `persondetail` | 按手机号解析 staffId | push 扩展回写 |
| iHR | 员工基础信息更新 | 回写紧急联系人 | push 扩展回写 |
| iHR | 教育经历创建 V2 | 回写教育经历 | push 扩展回写 |

---

## 13. 验收标准

| 序号 | 验收点 | 验收方式 | 通过标准 |
|------|--------|----------|----------|
| 1 | 快照入库 | 手动 | `/sync` 返回 `step1aTotal>0`；主表/3 子表/状态表数据完整，状态为 `PENDING` |
| 2 | 幂等 | 手动 | 连续执行两次 `/sync`，表数据不重复，`updated_at` 更新 |
| 3 | 部门补全 | 手动 | 有 jobId 的记录 `moka_department_code` 已回写；同一 jobId 不重复调接口 |
| 4 | Offer 补全 | 手动 | `check_in_date`、`salary_number`、`offer_*` 字段已回写 |
| 5 | 登记表落库 | 手动 | 紧急联系人 4 字段有值；教育经历行数与 Moka 一致，重复同步不累积 |
| 6 | 推送成功 | 手动 | iHR 侧可查到新增待入职；状态 `SUCCESS` 且 `ihr_entry_id` 非空 |
| 7 | 跳过校验 | 手动 | 缺姓名/手机号/入职日期/部门的记录为 `SKIPPED` 且原因可读 |
| 8 | 单条失败隔离 | 手动 | 某条 iHR 失败时其余记录正常处理，汇总 `failed` 计数正确 |
| 9 | 薪资补数 | 手动 | 首次执行 `updatedCount>0`；再次执行 `missingCount` 减少直至 `{0,0}` |
| 10 | 状态不重置 | 手动 | 已 `SUCCESS` 记录再次 `/sync` 后状态仍为 `SUCCESS` |
| 11 | 扩展回写 | 手动 | 能解析到 staffId 时花名册紧急联系人/教育经历被更新；解析不到时主状态仍 `SUCCESS` |
| 12 | 编译 | 自动 | `mvn -DskipTests compile` 通过 |

---

## 14. 风险与待确认事项

| 编号 | 风险/问题 | 影响 | 建议 |
|------|-----------|------|------|
| R-01 | Step 1a 将全部翻页与 upsert 包在 120s 事务内 | 待入职人数多时存在长事务、锁表与超时风险 | 大数据量时改为分批提交 |
| R-02 | 无并发锁 | 并发触发 `push-ihr` 可能重复创建 iHR 待入职 | 运维串行触发；后续增加分布式锁或状态抢占 |
| R-03 | 部门匹配只用 `moka_department_code`，未使用 `offer_department_code` | 职位部门与实际入职部门不一致时会推错部门或 `SKIPPED` | 业务确认是否应改为「Offer 部门优先、职位部门兜底」 |
| R-04 | `offer_department_code` 实际存的是 HCM 部门 ID | 字段命名与语义不一致，易误用 | 明确字段口径，必要时重命名或增加注释 |
| R-05 | 未校验 Offer 审批状态 | Offer 未审批/已拒绝的候选人仍会被推送 | 业务确认是否需按 `offer_status` 拦截 |
| R-06 | 薪资为原始字符串、无单位与类型 | 下游无法直接用于算薪 | 明确 `salaryNumber` 的格式/周期，补充 `salaryType` 落库 |
| R-07 | `FAILED/SKIPPED` 默认重新入队 | 数据未修复时会反复重推、反复失败 | 运维按需指定 `status`；或增加重试次数上限 |
| R-08 | Moka 接口 QPS 限制 | 批量补全可能触发限流 | 客户端已按 20/100 分批，必要时增加间隔 |
| R-09 | `staffType` 枚举值 `INTERSHIP` 疑似拼写问题 | 与 iHR 枚举不一致可能导致校验失败 | 联调时与 iHR 确认正确枚举值 |

---

## 15. 变更记录

| 日期 | 修改人 | 修改内容 |
|------|--------|----------|
| 2026-10-12 | hongfu_zhou@cacch.com | v1.x/v2.0 设计方案：两步走、5 表快照、职位与 Offer 补全 |
| 2026-12-01 | hongfu_zhou@cacch.com | v3.0 按代码现状重写：补充 Step 1d 登记表落库、薪资补数接口、实际字段映射、状态规则、验收标准与风险清单 |
