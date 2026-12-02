---
description: cacch-integration-platform 项目完整规范手册（架构、编码、日志、事务、Git 提交等，按需查阅）
alwaysApply: false
---

# cacch-integration-platform 项目规则
# 适用：Spring Boot 4 + Java 21 模块化单体集成中台

> **常驻强约束**见 `.trae/rules/project-core-constraints.md`（核心红线）与 `.trae/rules/workflow-three-step.md`（三步流程）。
> 本文件为完整参考手册（含细则、示例、需求文档模板），按需读取；两者冲突时以本文件原文为准。

---

## 一、项目上下文

你正在开发 **cacch-integration-platform**，这是一个企业级多系统集成中台，基于 Spring Boot 4 构建，采用模块化单体架构，当前以单项目方式部署，后续可按业务域垂直拆分为微服务。

核心目标：标准化对接内外部第三方业务系统，提供统一的接口适配、数据同步、消息转发与能力封装。

---

## 二、技术栈约束

| 组件 | 版本 | 说明 |
|------|------|------|
| Java | 21 LTS | 推荐 Amazon Corretto 21 / Eclipse Temurin 21 |
| Spring Boot | 4.0.6 | 基于 Jakarta EE 11 |
| MyBatis-Plus | 3.5.16 | 持久层增强框架 |
| PostgreSQL | 12.22 | 主数据库 |
| Flyway | 12.4.0 | Schema 版本化迁移 |
| AWS SDK v2 | 2.42.36 | 对接 MinIO（S3）和 SQS |
| Caffeine | 3.1.8 | JVM 堆内缓存 |
| Redis | Lettuce 客户端 | 分布式缓存 |
| MapStruct | 1.6.3 | 编译期对象转换 |
| BCrypt | at.favre.lib 0.10.2 | API Key 安全哈希 |
| PostgreSQL JDBC | 42.7.7 | PostgreSQL JDBC 驱动 |
| Lombok | 1.18.36 | 编译期代码简化 |

- 所有依赖版本由父 POM 统一管控，**不得在子模块 pom.xml 中自行指定版本号**（父 POM 已声明的依赖）。
- 禁止引入父 POM 未声明的依赖，如需新增依赖，先在父 POM 的 `<dependencyManagement>` 中声明版本，再在子模块中引用。

---

## 三、模块架构规则

### 3.1 模块职责边界（严格遵守，不得越界）

| 模块 | 职责 | 禁止事项 |
|------|------|----------|
| `cacch-integration-common` | 全局常量、工具类、统一异常、统一返回体、通用注解、基础 DTO、**可被多模块引用的配置 POJO** | 不得包含任何业务逻辑；不得依赖其他子模块 |
| `cacch-integration-dao` | 数据库实体 DO、Mapper 接口、MyBatis-Plus 配置 | 仅做数据读写；禁止拼接业务逻辑；不得依赖 service/manager |
| `cacch-integration-service` | 单聚合内核心业务逻辑 | 不做跨聚合流程编排；不控制跨服务事务；不得依赖 manager |
| `cacch-integration-manager` | 跨聚合流程编排、全局事务控制、多服务聚合查询 | 不直接操作数据库；不编写单表 CRUD 逻辑；**不得依赖 web 模块** |
| `cacch-integration-integration` | 第三方系统客户端封装、协议转换、接口适配 | 业务层不得直接调用第三方 SDK，必须通过此模块 |
| `cacch-integration-async` | SQS 消息消费、异步任务调度、批量数据处理 | 解耦主流程，不得同步阻塞主线程；**不得依赖 web 模块** |
| `cacch-integration-web` | Controller、配置文件、启动类、全局异常处理、MapStruct Converter | 仅做参数校验、请求转发、结果封装；不含业务逻辑 |

### 3.2 依赖流向（单向严禁反向）

```
web → async / manager → service → dao → common
web → manager → service → integration → common
service → integration → common
manager → integration → common
async → manager / service → … → common
```

完整依赖关系：

| 模块 | 允许依赖 |
|------|----------|
| `web` | manager、async、common（间接） |
| `async` | manager、service（及其传递依赖） |
| `manager` | service、integration |
| `service` | dao、integration |
| `integration` | common |
| `dao` | common |
| `common` | 无内部子模块 |

- **下层模块不得依赖上层模块**（如 `service` 不能依赖 `manager`，`dao` 不能依赖 `service`，**manager/async 不能依赖 web**）。
- 模块间调用必须通过接口层（`{biz}.api` 包下的接口），**禁止直接依赖实现类**。
- 禁止循环依赖。

### 3.3 包名规范

- 顶层包名：`com.cacch.integration`
- **核心原则：各模块内按业务域（小写）划分子包，再按技术职责分层**，禁止将所有业务类平铺在 `api`、`controller` 等顶层包下。
- 业务域包名使用小写英文，与第三方系统或业务模块对应，例如：`wecom`（企业微信）、`apikey`（API 密钥）、`meeting`（会议管理）。

#### 3.3.1 各模块包路径模式

| 模块 | 包路径模式 | 企微示例 |
|------|-----------|---------|
| **common** | `common.constant.{biz}` | `common.constant.keruyun.KeruyunCommonConstants` / `KeruyunPathConstants` / `KeruyunOrderConstants` |
| **common** | `common.constant.redis`（基础设施） | `common.constant.redis.RedisConstants` |
| **common** | `common.config.{biz}` | `common.config.wecom.WeComProperties` |
| **common** | `common.{exception\|result\|utils}`（跨域通用） | `common.exception.BizException` |
| **dao** | `entity.{biz}` / `mapper.{biz}` | `entity.meeting.MeetingRecordDO` |
| **service** | `service.{biz}.api` / `service.{biz}.api.impl` | `service.wecom.api.IWeComTokenService` |
| **manager** | `manager.{biz}.api` / `manager.{biz}.api.impl` | `manager.wecom.api.IWeComTokenManager` |
| **integration** | `integration.{biz}.client` / `integration.{biz}.client.dto` | `integration.wecom.client.WeComTokenClient` |
| **integration** | `integration.{biz}.adapter` | `integration.wecom.adapter.WeComAdapter` |
| **integration** | `integration.config`（基础设施） | `integration.config.RestTemplateConfig` |
| **async** | `async.{biz}.task` / `async.{biz}.consumer` | `async.wecom.task.WeComTokenRefreshTask` |
| **web** | `controller.{biz}` | `controller.wecom.WeComSmartSheetController` |
| **web** | `convert.{biz}` | `convert.wecom.SmartSheetConverter` |
| **web** | `dto.{biz}.vo` / `dto.{biz}.request` | `dto.wecom.vo.SmartSheetVO` |
| **web** | `config.{biz}` | `config.wecom.WeComConfiguration` |
| **web** | `exception`（跨域通用） | `exception.GlobalExceptionHandler` |

#### 3.3.2 业务域包划分规则

- 新增业务功能时，**先确定业务域 `{biz}`**，再按上表选择对应模块与包路径。
- 同一业务域的 Controller、Manager、Service、Client、Converter、DTO 必须使用**相同的 `{biz}` 包名**。
- 跨业务域的通用能力（异常、返回体、Redis 前缀等）放在无 `{biz}` 的公共包中。
- 禁止在 `service.api`（无业务域）等顶层包下直接新建业务类。

```java
// 正确 —— 企微智能表格 Controller 放在 controller.wecom 包
package com.cacch.integration.controller.wecom;

// 正确 —— 企微 Manager 接口放在 manager.wecom.api 包
package com.cacch.integration.manager.wecom.api;

// 错误（禁止 —— 业务类平铺在顶层 controller 包）
package com.cacch.integration.controller;
public class WeComSmartSheetController { ... }
```

#### 3.3.3 完整包结构示例（企微业务域）

```
common/constant/wecom/WeComConstants.java
common/constant/redis/RedisConstants.java
common/config/wecom/WeComProperties.java
service/wecom/api/IWeComTokenService.java
service/wecom/api/impl/WeComTokenServiceImpl.java
manager/wecom/api/IWeComTokenManager.java
manager/wecom/api/impl/WeComTokenManagerImpl.java
integration/wecom/client/WeComTokenClient.java
integration/wecom/client/dto/smartsheet/WeComGetSheetResponse.java
async/wecom/task/WeComTokenRefreshTask.java
controller/wecom/WeComSmartSheetController.java
convert/wecom/SmartSheetConverter.java
dto/wecom/vo/SmartSheetVO.java
config/wecom/WeComConfiguration.java
```

### 3.4 配置类归属规范

| 类型 | 所在模块 | 说明 |
|------|----------|------|
| 配置 POJO（如 `WeComAppConfig`） | `common.config.{biz}` | 纯数据类，无 Spring 注解，可被 manager/async 引用 |
| `@ConfigurationProperties` 绑定类 | `common.config.{biz}` | 使用构造器绑定（不可变），**禁止** `@Component` |
| `@EnableConfigurationProperties` 注册 | `web.config.{biz}` | 仅在启动层注册 Bean |
| HTTP 客户端、RestTemplate 等 | `integration.config` | 第三方基础设施配置（跨业务域） |

```java
// common 模块 — 配置 POJO + 绑定类（wecom 业务域）
package com.cacch.integration.common.config.wecom;

@ConfigurationProperties(prefix = "wecom")
public class WeComProperties {
    private final List<WeComAppConfig> apps;
    public WeComProperties(List<WeComAppConfig> apps) { ... }
}

// web 模块 — 注册 Bean
package com.cacch.integration.config.wecom;

@Configuration
@EnableConfigurationProperties(WeComProperties.class)
public class WeComConfiguration {}
```

---

## 四、代码分层规范

采用「Controller → Manager → Service → Mapper」四层架构，各层职责严格隔离：

### Controller 层
- 仅做：参数校验（`@Valid`）、调用 Manager/Service、使用统一返回体封装结果
- 禁止：编写任何业务逻辑、直接操作数据库、直接调用 Mapper、直接调用第三方 Client

**Controller 路由规则：**

| 场景 | 调用层 | 示例 |
|------|--------|------|
| 单聚合 CRUD、无跨域编排 | Controller → **Service** | 查询单个 API Key |
| 跨聚合编排、多 Service 协作、需全局事务 | Controller → **Manager** | 创建订单并扣减库存 |
| 需从配置解析 secret 再调用下游 | Controller → **Manager** | 按 corpid/appKey 获取企微 Token |

```java
// 正确示例 — 跨聚合走 Manager
@PostMapping("/api/v1/api-keys")
public Result<ApiKeyVO> createApiKey(@Valid @RequestBody CreateApiKeyRequest request) {
    return Result.success(apiKeyManager.createApiKey(request));
}

// 正确示例 — 单聚合读走 Service
@GetMapping("/api/v1/api-keys/{id}")
public Result<ApiKeyVO> getApiKey(@PathVariable Long id) {
    return Result.success(apiKeyConverter.toVO(apiKeyService.getById(id)));
}
```

### Manager 层
- 仅做：跨聚合流程编排、全局事务控制（数据库写操作的 `@Transactional`）、多 Service 结果聚合
- 禁止：直接注入 Mapper、编写单表 CRUD 逻辑

### Service 层
- 仅做：单一聚合内的业务逻辑、操作对应聚合根数据
- 禁止：跨聚合调用其他 Service 的写操作、控制跨服务事务、依赖 Manager
- 第三方调用须通过 `integration` 模块的 Client/Adapter，禁止直接使用 `RestTemplate` 或 AWS SDK

### Mapper 层
- 仅做：数据库 SQL 交互
- 禁止：拼接任何业务逻辑、调用其他 Mapper 外的 Bean

### Integration 层调用链

```
Service / Manager → Adapter（可选，协议/参数转换）→ Client（HTTP / SDK 封装）
```

- **Client**：封装 HTTP/SDK 原始调用，处理 URL、序列化、超时
- **Adapter**：在 Client 之上做业务语义转换（请求组装、响应映射、错误码转换）
- 简单场景可省略 Adapter，直接使用 Client；复杂对接建议引入 Adapter

---

## 五、对象转换规范

- **所有 DO ↔ DTO/VO 转换必须通过 MapStruct 实现**，禁止手动 setter/getter 堆砌。
- Converter 接口统一放在 `cacch-integration-web` 模块的 `convert.{biz}` 包下（如 `convert.wecom.SmartSheetConverter`）。
- MapStruct 接口声明为 `@Mapper(componentModel = "spring")`。
- integration 模块内部的第三方响应 DTO（如 `WeComTokenResponse`）可在 integration 包内转换，不必放到 web。

```java
// 正确示例
@Mapper(componentModel = "spring")
public interface ApiKeyConverter {
    ApiKeyVO toVO(ApiKeyDO apiKeyDO);
    ApiKeyDO toDO(CreateApiKeyRequest request);
}

// 错误示例（禁止）
ApiKeyVO vo = new ApiKeyVO();
vo.setId(apiKeyDO.getId());
vo.setName(apiKeyDO.getName());
```

---

## 六、数据库开发规范

### 6.1 表结构规范
- 所有表必须包含以下标准字段：

```sql
id          BIGINT PRIMARY KEY,          -- 主键（见 6.5 主键策略）
created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,  -- 创建时间
updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,  -- 更新时间
is_deleted  SMALLINT NOT NULL DEFAULT 0  -- 逻辑删除标记（0正常 1删除）
```

- 表名统一前缀 `t_integration_`，全小写，下划线分隔，例如 `t_integration_api_key`。

### 6.2 Schema 变更规范
- **禁止直接修改数据库结构**，所有变更必须通过 Flyway 脚本提交。
- Flyway 脚本命名：`V{版本号}__{描述}.sql`，版本号递增，**禁止修改已执行脚本**。
- 脚本路径：`cacch-integration-web/src/main/resources/db/migration/`
- **执行策略（test/prod 共用库）**：
  - `spring.profiles.active=test`：**唯一**允许 Flyway 自动迁移的环境（`spring.flyway.enabled=true`）
  - `spring.profiles.active=prod`：**禁止** Flyway 自动迁移（`spring.flyway.enabled=false`），生产启动不得改表
  - 新增脚本先在 test 环境启动验证，prod 仅使用已迁移完成的表结构

### 6.3 PostgreSQL 12 兼容约束
- **禁止使用 `MERGE` 语法**，幂等写入统一使用 `INSERT ... ON CONFLICT DO UPDATE`。
- 分区表避免复杂嵌套设计。
- 大表需提前配置 `autovacuum` 参数，定期检查表膨胀。
- JSON 字段使用 `JSONB` 类型（PostgreSQL 12 支持）。

### 6.4 MyBatis-Plus 使用规范
- 实体类使用 `@TableName`、`@TableId`、`@TableField` 注解。
- 逻辑删除字段使用 `@TableLogic`，配合全局配置。
- 复杂查询使用 `LambdaQueryWrapper`，禁止字符串拼接 SQL。
- 主键生成使用 `@TableId(type = IdType.ASSIGN_ID)`（雪花算法），与 Flyway 中 `BIGINT` 主键一致。

### 6.5 主键策略
- 所有业务表主键为 `BIGINT`，由 MyBatis-Plus 雪花算法生成，**禁止**数据库自增。
- Flyway 脚本中主键列不加 `SERIAL` / `AUTO_INCREMENT`。

---

## 七、安全规范

- **API Key、密钥、密码等敏感信息禁止硬编码**，必须通过 `application-{profile}.yml` 或配置中心注入。
- 所有对外接口必须经过鉴权校验（API Key 或 JWT）与参数合法性校验。
- 敏感数据存储必须做哈希（BCrypt）或加密处理，**禁止明文存储**。
- 第三方系统的 AccessKey/SecretKey 统一通过配置注入，不得出现在代码中。
- API Key 可存储前缀标识（短标识），完整密钥仅存 BCrypt 哈希。

---

## 八、命名规范

### 类命名
| 类型 | 命名规则 | 示例 |
|------|----------|------|
| 数据库实体 | `{业务名}DO` | `ApiKeyDO` |
| 请求 DTO | `{操作}{业务名}Request` | `CreateApiKeyRequest` |
| 响应 VO | `{业务名}VO` | `ApiKeyVO` |
| Service 接口 | `I{业务名}Service` | `IApiKeyService` |
| Service 实现 | `{业务名}ServiceImpl` | `ApiKeyServiceImpl` |
| Manager 接口 | `I{业务名}Manager` | `IApiKeyManager` |
| Manager 实现 | `{业务名}ManagerImpl` | `ApiKeyManagerImpl` |
| Mapper 接口 | `{业务名}Mapper` | `ApiKeyMapper` |
| Controller（正式端点） | `{业务域}Controller` | `IhrStaffController` |
| Controller（测试端点） | `Test{业务域}Controller` | `TestIhrStaffController` |
| 第三方业务聚合 Client | `{业务域}Client` | `IhrStaffClient`（承载该域所有 HTTP 调用方法） |
| 第三方响应基类 | `{业务域}BaseResponse` | `IhrBaseResponse` |
| 第三方通用分页 | `{业务域}PageInfo` | `IhrPageInfo` |
| 第三方单接口业务数据 DTO | `{业务域}{接口语义}Info` | `IhrStaffBasicInfo`（response.data 对象字段映射） |
| 第三方单接口完整响应 DTO | `{业务域}{接口语义}Response` extends `{业务域}BaseResponse` | `IhrStaffBasicResponse` |
| 适配器 | `{系统名}Adapter` | `WeComAdapter` |
| MapStruct 转换器 | `{业务名}Converter` | `ApiKeyConverter` |
| 全局异常处理 | `GlobalExceptionHandler` | — |

**聚合类规则（严格遵守）**：
- **一个业务域一个聚合 Client**：如 `IhrStaffClient` 承载员工域所有 HTTP 调用方法，**禁止按单接口建 Client**（如 `IhrStaffIdsClient` / `IhrStaffBasicClient` 均禁止）。
- **一个业务域一个 Service 接口 + 实现**：如 `IIhrStaffService` + `IhrStaffServiceImpl` 承载该域所有业务方法，**禁止按单接口拆分 Service**。
- **Controller 按业务域聚合**：正式端点 `{业务域}Controller`、测试端点 `Test{业务域}Controller`，**禁止按单接口建 Controller**。
- 测试 Controller 路由 `/api/v1/test/{domain}/...`、正式 Controller 路由 `/api/v1/{domain}/...`，**URL + 类名双保险隔离**，测试完成可单独删除 Test 类。
- 以上三条聚合规则不适用于 Manager 层（Manager 按跨聚合编排粒度拆分）和 Mapper 层（Mapper 按表粒度拆分）。
- **第三方接口对接结构**：Client 抽象基类、统一响应基类、请求 DTO、常量三分类、测试端点等完整约定见 `.trae/rules/java-third-party-integration.md`，新增第三方接口必须遵守；存量实现不强制迁移。

### 接口 URL 命名
- RESTful 风格，名词复数，小写连字符：`/api/v1/api-keys`
- 查询：`GET /api/v1/api-keys`、`GET /api/v1/api-keys/{id}`
- 新增：`POST /api/v1/api-keys`
- 更新：`PUT /api/v1/api-keys/{id}`
- 删除：`DELETE /api/v1/api-keys/{id}`
- 分页查询：`GET /api/v1/api-keys?page=1&size=20`

### 常量类命名

- **业务域内按三类严格隔离**，放在 `common.constant.{biz}` 包下，职责零重叠：

| 常量类 | 命名模式 | 承载内容 | 不包含 |
|--------|----------|----------|--------|
| Path 类 | `{业务域}PathConstants` | 该业务域下所有接口 URL 路径字符串 | BIZ 标识、业务枚举、默认值、buildAction |
| 业务参数类 | `{业务域}{模块}Constants` 或 `{业务域}Constants` | 接口请求可选值枚举（如 staffStatus、idCardType）、默认值 | BIZ 标识、buildAction、PATH 字符串 |
| 日志域类 | `{业务域}{模块}LogConstants` 或 `{业务域}LogConstants` | LOG_BIZ 常量、buildAction() 工具方法 | 任何业务参数、PATH 字符串 |

- **枚举值常量命名**：`{域}_{属性}_{值}` 全大写下划线，如 `STAFF_STATUS_IN_SERVICE`、`STAFF_TYPE_FULLTIME`、`SEX_MALE`。`{域}_{属性}` 前缀在同一类内保持一致。
- **旧合并类兼容**：已存在的历史业务域常量类（如 `IhrConstants`、`WeComConstants`）保持不动；新接口一律按上述三类新建，待全量迁移完毕再统一处理旧类。
- **单接口专有常量**：若某接口存在独有的非枚举参数（如 `KeruyunOrderConstants.QUERY_MAX_DAYS = 31`），可额外建 `{业务域}{接口}Constants`，仅限**该接口唯一使用**的常量，禁止跨接口复用。
- 每个常量类声明为 `final`，提供私有构造器，禁止实例化。
- 跨常量类可互相引用（如 `{业务域}LogConstants` 引用 `RedisConstants.KEY_PREFIX`），但不得引入业务逻辑。
- 常量命名：全大写下划线（`TOKEN_URL`），工具方法使用 camelCase（`tokenRedisKey()`）。

```java
// 正确 —— 三类严格隔离（以 iHR 员工域为例）
package com.cacch.integration.common.constant.ihr;

// Path 类 —— 仅接口 URL
public final class IhrPathConstants {
    private IhrPathConstants() {}
    public static final String STAFF_IDS_LIST_PATH = "/openapi/thirdparty/api/staff/v1/staffs/ids";
    public static final String STAFF_BASIC_PATH = "/openapi/thirdparty/api/staff/v1/staffs/%s/basic";
}

// 业务参数类 —— 仅枚举 + 默认值
public final class IhrStaffConstants {
    private IhrStaffConstants() {}
    public static final String STAFF_STATUS_IN_SERVICE = "IN_SERVICE";
    public static final String STAFF_STATUS_QUIT = "QUIT";
    public static final int DEFAULT_PAGE_SIZE = 500;
}

// 日志域类 —— 仅 LOG_BIZ + buildAction
public final class IhrStaffLogConstants {
    private IhrStaffLogConstants() {}
    public static final String LOG_BIZ = "iHR员工域";
    public static String buildAction(String action) { return action; }
}
```

---

## 九、统一返回体与异常规范

所有接口统一使用 `common` 模块的 `Result<T>` 包装返回值：

```java
// 成功
Result.success(data)
Result.success()

// 失败
Result.fail(ResultCode.XXX)
Result.fail(ResultCode.XXX, "自定义消息")
Result.fail(BizException)
```

- **禁止在 Controller 中直接返回裸实体或裸 DTO**。
- 异常统一由 `web.exception.GlobalExceptionHandler`（`@RestControllerAdvice`）捕获，转换为 `Result` 格式返回。
- Controller **禁止 catch 业务异常**，让异常自然抛给全局处理器。
- Service/Manager 层通过 `throw new BizException(ResultCode.XXX)` 抛出业务异常。

### 错误码号段

| 号段 | 用途 | 示例 |
|------|------|------|
| `0` | 成功 | `SUCCESS` |
| `400xx` | 客户端 / 参数错误 | `PARAM_ERROR`、`PARAM_MISSING`、`PARAM_INVALID` |
| `500xx` | 第三方集成错误 | `INTEGRATION_ERROR`、`INTEGRATION_TIMEOUT` |
| `999xx` | 系统内部错误 | `SYSTEM_ERROR` |

- 新增错误码须同步更新 `common.result.ResultCode` 枚举，按号段归类。

---

## 十、异步与消息规范

- SQS 消息消费逻辑统一放在 `cacch-integration-async` 模块的 `consumer` 包下。
- 定时任务（`@Scheduled`）统一放在 `async.{biz}.task` 包下。
- `@EnableScheduling` 仅在 web 启动类声明。
- 消息消费必须保证幂等性：消费前检查处理状态，避免重复处理。
- 消费失败需记录错误日志并视情况入死信队列，**不得静默吞掉异常**。
- 定时任务中单个条目失败不得阻断其余条目处理（逐条 try-catch 并统计成功/失败数）。

---

## 十一、日志规范

- **唯一配置入口**：`cacch-integration-web/src/main/resources/logback-spring.xml`，禁止在 `application*.yml` 中配置 `logging.level`、`logging.file` 等（避免与 logback 冲突）。
- 使用 SLF4J + `@Slf4j`（Lombok），禁止直接使用 `System.out.println` 或 MyBatis `StdOutImpl`。
- **TraceId**：HTTP 请求由 `TraceIdFilter` 写入 MDC（键名 `traceId`），logback 格式 `%X{traceId}` 自动输出；跨服务可通过请求头 `X-Trace-Id` 传递。
- 关键业务节点必须打印日志，但**业务层（Controller/Service/Manager）禁止打印完整请求体/敏感字段**。
- **三方 Client 入参/出参（强制）**：`integration` 模块调用外部系统时，每个接口必须在 Client 内用 INFO 打印**完整入参与出参**（经 `ThirdPartyHttpLogSupport` 脱敏）。细则见 `.trae/rules/java-third-party-http-io-logging.md`。
- **日志前缀必须使用中文方括号 `【业务标识】`**，禁止使用英文方括号 `[业务标识]`。
- 格式：`log.info("【ApiKey】创建成功，keyId={}", keyId);`（`【】` 后直接接中文描述，无需额外空格）。
- 日志级别（在 logback-spring.xml 按 profile 配置）：
  - `DEBUG`：调试信息 / 测试环境 SQL，生产环境不开启
  - `INFO`：正常业务流程节点；**逻辑提前终止（跳过/中断/条件不满足 return）与异常处理路径也必须打 INFO**，说明原因与关键业务键，禁止静默终止或吞异常；三方 Client 的入参/出参亦为 INFO
  - `WARN`：可恢复的异常情况（含 BizException）
  - `ERROR`：需要介入处理的错误，必须附带异常堆栈
- **逻辑终止 / 异常 INFO 强制要求**（细则见 `.trae/rules/java-info-logging-on-exit.md`）：
  - 前置条件不满足提前返回、跳过当前记录/批次、业务中断不再继续后续步骤，均须 `log.info` 提示
  - `catch` 或异常分支终止本条/本批处理时，须先/同时打 INFO 说明业务影响；技术细节仍用 `WARN`/`ERROR` 并附堆栈
- **禁止在日志中打印敏感信息**（API Key 明文、密码、Token、secret 等），须脱敏后输出。

```java
// 正确示例 —— traceId 由 logback 自动输出，业务日志只需写消息
log.info("【ApiKey】创建成功，keyId={}, name={}", keyId, name);
log.error("【WeComToken】获取 token 失败, corpid={}", corpid, e);

// 错误示例（禁止）
System.out.println("创建成功");
log.info("[ApiKey] 创建成功");           // 禁止使用英文方括号
log.info("apiKey原文: {}", rawApiKey);
log.info("request={}", request);  // 业务层禁止；三方 Client 须走 ThirdPartyHttpLogSupport
```

日志输出示例：
```
2026-04-20 10:00:00.123 [http-nio-8081-exec-1] [traceId:a1b2c3d4e5f6...] INFO  c.c.i.controller.wecom.WeComSmartSheetController - 【WeComSmartSheet】查询子表...
2026-07-11 14:13:26.123 [http-nio-8081-exec-2] [traceId:...] INFO  c.c.i.i.crm.client.CrmClient - 【Crm】查询订单入参, url=https://..., 入参={...}
2026-07-11 14:13:26.456 [http-nio-8081-exec-2] [traceId:...] INFO  c.c.i.i.crm.client.CrmClient - 【Crm】查询订单出参, 出参={...}
```

---

## 十二、事务控制规范（强制）

**核心原则：`@Transactional` 仅用于 MyBatis 数据库操作，Redis 缓存、HTTP 调用、文件 I/O 不得加数据库事务注解。**

### 12.1 适用范围

| 操作类型 | 是否使用 `@Transactional` |
|----------|---------------------------|
| MyBatis 写操作（INSERT/UPDATE/DELETE） | **必须** |
| MyBatis 只读查询（纯 DB） | 可选（复杂查询建议只读事务） |
| Redis 缓存读写 | **禁止** |
| HTTP / 第三方 API 调用 | **禁止** |
| 混合 DB + Redis / HTTP 的方法 | 仅 DB 部分拆到独立方法，由 Manager 编排 |

### 12.2 事务声明规则

- 涉及数据库写操作的方法，**必须显式使用 `@Transactional`**，禁止空注解。
- **禁止使用空注解 `@Transactional`**，必须显式设置 `rollbackFor`、`propagation`、`readOnly`、`timeout`：

```java
// 错误示例（禁止 —— 完全依赖默认值）
@Transactional
public void updateOrder(OrderVO vo) { ... }

// 正确示例 —— 显式声明所有关键属性
@Transactional(
    rollbackFor = Exception.class,
    propagation = Propagation.REQUIRED,
    readOnly = false,
    timeout = 30
)
public void updateOrder(OrderVO vo) { ... }
```

### 12.3 各属性必须显式设置

| 属性 | 要求 | 说明 |
|------|------|------|
| `rollbackFor` | **必须设为 `Exception.class`** | 所有业务异常也必须触发回滚 |
| `propagation` | **必须显式指定** | 禁止依赖默认 `REQUIRED` |
| `readOnly` | **必须显式指定** | DB 读操作 `true`，写操作 `false` |
| `timeout` | **必须显式设置** | 写操作默认 30s，读操作默认 10s |
| `isolation` | 涉及高并发或一致性要求时必须显式设置 | 默认 `DEFAULT` 只在简单场景可用 |

### 12.4 传播行为使用场景

| 场景 | 传播行为 | 说明 |
|------|----------|------|
| Manager 层跨聚合编排主方法 | `Propagation.REQUIRED` | 作为事务入口 |
| Service 层单聚合写操作（被 Manager 调用） | `Propagation.REQUIRED` 或 `MANDATORY` | `MANDATORY` 强制调用方已开事务 |
| 独立事务（审计日志、SQS 消费） | `Propagation.REQUIRES_NEW` | 不受外部事务回滚影响 |
| 只读 DB 查询 | `Propagation.SUPPORTS` | 有事务则加入，无事务也可执行 |

### 12.5 分层事务职责

| 层级 | 事务职责 | 规则 |
|------|----------|------|
| **Controller** | **禁止使用 `@Transactional`** | 不做任何事务控制 |
| **Manager** | 事务入口，全局事务控制 | DB 写操作必须显式声明事务 |
| **Service** | 参与事务（由 Manager 驱动） | 可声明 `MANDATORY` 强制调用方开事务 |
| **Mapper/DAO** | **禁止使用 `@Transactional`** | 数据库交互层不控制事务 |
| **Async 消费者** | 独立事务 | 每次消息消费使用 `REQUIRES_NEW` |

### 12.6 禁止事项

- **禁止将 `@Transactional` 加在类级别**，必须精确到方法级别。
- **禁止在 `private` 方法上使用 `@Transactional`**（Spring AOP 代理无效）。
- **禁止在同一个类中自调用事务方法**（自调用不走代理）。须拆分到独立 Bean。
- **禁止在事务内执行远程 HTTP 调用、Redis 操作、文件 I/O**，避免长事务与无效注解。
- **禁止 try-catch 吞掉异常后不抛出**，否则事务不会回滚。

---

## 十三、依赖注入规范（强制）

**核心原则：禁止使用字段注入（`@Autowired`），所有依赖必须通过构造器注入。**

### 13.1 注入方式规则

```java
// 错误示例（禁止 —— 字段注入）
@Service
public class ApiKeyServiceImpl implements IApiKeyService {
    @Autowired
    private ApiKeyMapper apiKeyMapper;
}

// 正确示例 —— 构造器注入，配合 Lombok @RequiredArgsConstructor
@Slf4j
@Service
@RequiredArgsConstructor
public class ApiKeyServiceImpl implements IApiKeyService {
    private final ApiKeyMapper apiKeyMapper;
}
```

### 13.2 强制规则

- **所有依赖字段必须声明为 `private final`**，配合 Lombok `@RequiredArgsConstructor`。
- **禁止在字段上标注 `@Autowired`、`@Resource`、`@Inject`**。
- **禁止 Setter 注入**，除非有明确的循环依赖（此时应优先重构）。
- 配置属性类使用**构造器绑定**（不可变 `final` 字段或 Java Record），禁止 `@Data` + setter 绑定。

### 13.3 Spring Boot 4 配置属性写法

```java
// 正确 —— 不可变构造器绑定（Spring Boot 3+/4，无需 @ConstructorBinding）
@ConfigurationProperties(prefix = "wecom")
public class WeComProperties {
    private final List<WeComAppConfig> apps;
    public WeComProperties(List<WeComAppConfig> apps) {
        this.apps = apps != null ? List.copyOf(apps) : List.of();
    }
}

// 正确 —— 嵌套 POJO 使用 @Value 保证不可变
@Value
public class WeComAppConfig {
    String corpid;
    String appKey;
    String secret;
}

// 错误（禁止 —— setter 绑定）
@Data
@Component
@ConfigurationProperties(prefix = "wecom")
public class WeComProperties { ... }
```

### 13.4 特殊情况处理

| 场景 | 处理方式 |
|------|----------|
| 出现循环依赖编译报错 | **优先重构代码，消除循环依赖**，禁止用 `@Lazy` 掩盖问题 |
| `@Configuration` 类内部 `@Bean` 方法 | 通过方法参数注入，不使用字段注入 |
| 测试类 | 使用构造器注入或 `@MockBean` + 构造器，禁止字段 `@Autowired` |

---

## 十四、缓存规范

| 缓存 | 适用场景 | 模块 |
|------|----------|------|
| **Caffeine** | 进程内、Dashboard 高频只读统计 | web.config |
| **Redis** | 分布式共享、Token、认证、跨实例缓存 | service 层读写 |

- Redis Key 命名：`integration:{domain}:{identifier}`，前缀定义在 `RedisConstants.KEY_PREFIX`，业务 Key 组装方法放在对应业务 Constants 中（如 `WeComConstants.tokenRedisKey()`）。
- Token 类缓存 TTL 应略小于第三方有效期（如企微 7200s → 缓存 7000s）。
- 缓存未命中时的回源逻辑放在 Service 层，Manager 负责编排。

---

## 十五、测试规范

- 单元测试类命名：`{被测类名}Test`，放在对应模块的 `src/test/java` 下。
- 集成测试类命名：`{被测类名}IT`。
- 单元测试使用构造器注入 + mock 依赖，禁止字段 `@Autowired`。
- 新增 Flyway 脚本须在集成测试中验证可正常执行。
- 推荐集成测试使用 Testcontainers 启动 PostgreSQL / Redis。

---

## 十六、接口与文档注释规范（强制）

**核心原则：所有对外暴露的类与方法必须配有中文 Javadoc，且每个参数、返回值、异常均须说明含义与约束。**

### 16.1 适用范围

| 类型 | 类注释 | 方法注释 | 参数 `@param` | 返回值 `@return` | 异常 `@throws` |
|------|--------|----------|---------------|------------------|----------------|
| Service / Manager **接口**（`*.api`） | **必须** | 所有 public 方法 **必须** | **必须**（每个参数） | 非 `void` **必须** | 声明或可抛出时 **必须** |
| Service / Manager **实现类**（`*.api.impl`） | **必须** | 与接口一致；重写方法可省略重复说明，**业务逻辑与接口不同时须补充** | 同接口 | 同接口 | 同接口 |
| **Controller** | **必须** | 所有接口方法 **必须** | **必须**（含路径变量、查询参数、请求体） | **必须**（`Result<T>` 中 `T` 的含义） | 可预期业务异常时 **必须** |
| Integration **Client / Adapter** | **必须** | 所有 public 方法 **必须** | **必须** | 非 `void` **必须** | 第三方调用失败时 **必须** |
| **Mapper** 自定义方法 | 接口类 **必须** | 自定义 SQL 方法 **必须** | **必须** | 非 `void` **必须** | — |
| **DO / DTO / VO / Request** | **必须** | — | 非显而易见字段 **必须**用字段注释说明 | — | — |
| **枚举** | **必须** | 每个枚举常量建议一行说明 | — | — | — |
| **定时任务 / 消息消费者** | **必须** | 入口方法（如 `run`、`consume`）**必须** | 有参数时 **必须** | 非 `void` **必须** | — |
| 工具类 / 常量类 | **必须** | 所有 public 静态方法 **必须** | **必须** | 非 `void` **必须** | — |
| `private` 方法 | 不要求 | 逻辑复杂或非显而易见时建议补充 | — | — | — |

- 继承 `BaseMapper` 的默认 CRUD 方法**无需**重复编写 Javadoc。
- Lombok 生成的 getter/setter **无需**编写 Javadoc。

### 16.2 注释格式要求

- **语言**：描述使用简体中文，术语（如 `access_token`、`corpid`）可保留英文。
- **类注释**：说明职责边界、所属业务域；泛型类使用 `@param <T>` 说明类型参数。
- **方法注释**：首行一句话概括「做什么」；第二行起可补充业务规则、幂等性、缓存策略、调用约束等。
- **参数注释**：`@param 参数名 含义`；需说明单位、格式、取值范围、是否可空、与配置项/第三方字段的对应关系。
- **返回值**：`@return 含义`；集合需说明元素类型或空集合语义。
- **异常**：`@throws 异常类型 触发条件`。
- **作者**：所有公开 API 类必须添加 `@author hongfu_zhou@cacch.com`，禁止使用其他作者标识。
- **禁止**：无意义注释（如 `/** 获取 id */` 对 `getById(Long id)`）、复制参数名当说明、注释与实现不一致。

```java
/**
 * 企业微信 Token 服务接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComTokenService {

    /**
     * 获取企业微信 access_token（优先 Redis 缓存，miss 时调企微 API）
     *
     * @param corpid     企业 ID，对应配置 wecom.apps[].corpid
     * @param appKey     业务标识（如 address-book、customer-contact）
     * @param corpsecret 应用凭证密钥，不得记录到日志
     * @return access_token 字符串
     * @throws BizException 企微 API 调用失败或响应 errcode 非 0 时抛出
     */
    String getAccessToken(String corpid, String appKey, String corpsecret);
}
```

### 16.3 各层示例

**Controller：**

```java
/**
 * 会议管理 REST 接口
 *
 * @author hongfu_zhou@cacch.com
 */
@RestController
@RequestMapping("/api/v1/meetings")
public class MeetingController {

    /**
     * 按 ID 查询会议记录
     *
     * @param id 会议记录主键，对应 t_integration_meeting_record.id
     * @return 会议记录视图对象；不存在时由全局异常处理返回 404 业务码
     */
    @GetMapping("/{id}")
    public Result<MeetingRecordVO> getById(@PathVariable Long id) { ... }
}
```

**Manager / Service 实现类：**

```java
/**
 * 会议记录服务实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Service
@RequiredArgsConstructor
public class MeetingRecordServiceImpl implements IMeetingRecordService {
    // 简单委托接口的方法可不重复 Javadoc；下列方法因含额外业务规则须补充说明

    /**
     * 按状态查询会议记录列表（仅返回未逻辑删除数据，按 created_at 倒序）
     *
     * @param status 会议状态，取值见 {@link MeetingRecordStatusEnum}
     * @return 会议记录列表，无数据时返回空列表（非 null）
     */
    @Override
    public List<MeetingRecordDO> listByStatus(String status) { ... }
}
```

**Integration Client：**

```java
/**
 * 企微智能表格 HTTP 客户端
 *
 * @author hongfu_zhou@cacch.com
 */
public class WeComSmartSheetClient {

    /**
     * 分页拉取子表记录
     *
     * @param accessToken 企微 access_token
     * @param docId       文档 ID
     * @param sheetId     子表 ID
     * @param offset      分页偏移量，首次传 0
     * @param limit       每页条数，最大 100
     * @return 企微原始响应体
     * @throws BizException HTTP 非 2xx 或 errcode 非 0 时抛出
     */
    public WeComGetRecordsResponse getRecords(String accessToken, String docId, String sheetId, int offset, int limit) { ... }
}
```

**DO / Request 字段：**

```java
/**
 * 会议记录实体，映射表 t_integration_meeting_record
 *
 * @author hongfu_zhou@cacch.com
 */
@TableName("t_integration_meeting_record")
public class MeetingRecordDO {

    /** 企微智能表格中的行 record_id */
    private String recordId;

    /** 会议状态：PENDING / SYNCED / FAILED，见 MeetingRecordStatusEnum */
    private String status;
}
```

### 16.4 维护要求

- **新增**公开类或方法时，须同步编写完整 Javadoc，不得先提交裸接口再补文档。
- **修改**方法签名（增删改参数、改返回值、改异常）时，须同步更新对应 `@param` / `@return` / `@throws`。
- **重构**仅改实现不改契约时，检查注释是否仍准确；行为变更须更新方法说明。
- AI 生成代码时，Service/Manager 接口方法、Controller 端点、Client 公开方法**默认必须带完整 Javadoc**。

---

## 十七、Git 提交说明规范（Conventional Commits）

**遵循 [Conventional Commits](https://www.conventionalcommits.org/) 主流规范**，便于生成 CHANGELOG、语义化版本与 Code Review。

### 17.1 提交信息结构

```
<type>(<scope>): <subject>

<body>

<footer>
```

| 组成部分 | 是否必填 | 说明 |
|----------|----------|------|
| **type** | **必填** | 变更类型，见 17.2 |
| **scope** | 建议填 | 影响范围：模块名或业务域，见 17.3 |
| **subject** | **必填** | 简短摘要，中文，祈使语气，≤ 50 字，句末不加句号 |
| **body** | 可选 | 详细说明「为什么改」「改了什么影响」；与 subject 空一行 |
| **footer** | 可选 | 关联 Issue、Breaking Change、Co-authored-by 等 |

**单行提交（小改动）**：仅写 `<type>(<scope>): <subject>` 即可。

**多行提交（推荐用于功能/修复）**：subject 概括意图，body 补充细节，footer 关联追踪项。

### 17.2 type 类型（固定枚举）

| type | 含义 | 典型场景 |
|------|------|----------|
| `feat` | 新功能 | 新增 API、定时任务、对接能力 |
| `fix` | 缺陷修复 | 修复 Bug、异常处理、边界条件 |
| `docs` | 文档 | README、Rule、Javadoc、SQL 说明 |
| `style` | 格式 | 缩进、import 排序；**不含**逻辑变更 |
| `refactor` | 重构 | 结构调整，不改变外部行为 |
| `perf` | 性能优化 | 缓存、SQL、批处理优化 |
| `test` | 测试 | 新增/修改单元测试、集成测试 |
| `build` | 构建 | Maven、依赖版本、打包配置 |
| `ci` | CI/CD | GitHub Actions、流水线脚本 |
| `chore` | 杂项 | 不影响源码逻辑的维护性改动 |
| `revert` | 回滚 | 撤销某次提交 |

- **禁止**自造 type（如 `update`、`dev`、`修改`）。
- 一次 commit 只做一类事项；功能与格式化混改应拆分提交。

### 17.3 scope 范围

优先使用**业务域**，跨模块改动可使用**模块名**：

| 分类 | 可选值 | 示例 |
|------|--------|------|
| 业务域 | `wecom`、`meeting`、`apikey` | `feat(wecom): 支持智能表格分页查询` |
| 模块 | `common`、`dao`、`service`、`manager`、`integration`、`async`、`web` | `fix(dao): 修正会议记录逻辑删除条件` |
| 基础设施 | `db`、`config`、`deps` | `build(deps): 升级 MyBatis-Plus 至 3.5.16` |

- 影响多域时 scope 可省略：`refactor: 统一 Result 异常转换逻辑`。
- scope 使用小写英文，与包名 `{biz}` 保持一致。

### 17.4 subject 主题行规则

- 使用**中文**描述业务意图，type/scope 保持英文。
- 使用**祈使语气**（「添加」「修复」「移除」，而非「添加了」「修复了」）。
- 说明**做了什么**，而非仅罗列文件名（❌ `YML文件配置修改` → ✅ `chore(config): 调整 test 环境 Flyway 开关`）。
- 长度 ≤ 50 个字符（含标点）；超长细节放 body。
- 句末**不加**句号、感叹号。

### 17.5 body 正文（可选）

- 与 subject **空一行**书写。
- 说明：**变更动机**、**实现要点**、**对调用方/数据的影响**。
- 多条目使用 `-` 列表。
- 关联数据库变更时注明 Flyway 版本号。

```
feat(meeting): 支持会议纪要自动拉取

- 新增 MeetingMinutesService 轮询企微转写接口
- 新增 Flyway V1.2.0 会议纪要状态字段
- 定时任务每 5 分钟扫描 PENDING 状态记录
```

### 17.6 footer 页脚（可选）

| 标记 | 用途 | 示例 |
|------|------|------|
| `Closes #123` / `Fixes #123` | 合并后自动关闭 Issue | `Closes #42` |
| `Refs #123` | 仅关联，不自动关闭 | `Refs #42` |
| `BREAKING CHANGE:` | 不兼容变更（触发 major 版本） | 见下方示例 |
| `Co-authored-by:` | 多人协作 | `Co-authored-by: name <email>` |

```
feat(web)!: 会议 API 路径调整为 /api/v2/meetings

BREAKING CHANGE: 原 /api/v1/meetings 已废弃，调用方须同步修改。
```

- 破坏性变更可在 type 后加 `!`：`feat(scope)!: subject`。

### 17.7 本项目示例

```
feat(wecom): 实现 Token Redis 缓存与自动刷新

fix(meeting): 修复主表扫描任务重复处理同一 recordId

docs: 补充 Git 提交说明与 Javadoc 规范

refactor(integration): 抽取 SmartSheet 单元格解析为 Adapter

build(deps): 父 POM 统一声明 AWS SDK 版本

chore(config): 拆分 test/prod 环境企微配置

revert: feat(wecom): 实现 Token Redis 缓存与自动刷新
```

### 17.8 禁止事项

- ❌ `开发`、`修改`、`规则修改`、`日志修改` 等无 type 的模糊说明
- ❌ 一次 commit 混入多个不相关变更（功能 + 大规模格式化 + 依赖升级）
- ❌ subject 仅写文件名或模块名，不说明业务意图
- ❌ 提交 `target/`、`.class`、本地 IDE 配置等构建产物（应加入 `.gitignore`）

### 17.9 规范落地文件对照表

各项内容应写入的项目文件如下（按职责分层）：

| 规范内容 | 应写入的文件 | 作用 |
|----------|--------------|------|
| **完整提交规范**（结构、type、scope、示例、禁止项） | 本文件（`project_rules.md`）**第十七节** | 项目总规范；AI 与开发者共同遵循 |
| **提交时快速检查清单** | `.trae/rules/git-commit.md` | Trae 执行 commit 时自动加载的精简规则 |
| **贡献者可读说明**（可选） | `CONTRIBUTING.md` | 新人入职、对外协作的人类文档 |
| **`git commit` 编辑器模板**（可选） | `.gitmessage` | 执行 `git commit` 时预填结构提示 |
| **提交信息自动校验规则**（可选） | `commitlint.config.js` | commit-msg 钩子校验 type/格式 |
| **Git 钩子脚本**（可选） | `.husky/commit-msg` | 提交前调用 commitlint |
| **PR 描述模板**（可选） | `.github/pull_request_template.md` | Pull Request 的 Summary / Test plan |
| **版本发布变更记录**（可选） | `CHANGELOG.md` | 按版本汇总的对外变更日志 |

- **当前项目已落地**：本文件第十七节、`.trae/rules/git-commit.md`。
- **可选增强**：配置 `.gitmessage` + commitlint 可在本地强制校验；`CONTRIBUTING.md` 便于团队 onboarding。

---

## 十八、代码生成约束

生成代码时，必须严格遵守以下规则：

1. **确认模块归属**：根据功能判断代码应放在哪个模块，不得跨模块随意放置。
2. **确定业务域包名**：新增类必须先确定 `{biz}` 业务域，按 3.3 节包路径模式放置，禁止平铺在顶层 `api`/`controller` 包。
3. **检查依赖方向**：新增依赖前确认不违反单向依赖规则（尤其 manager/async 不得依赖 web）。
4. **使用规范类名**：严格按第八节命名规范生成类名和包名。
5. **禁止直接 new 实体赋值**：DO ↔ DTO 转换必须通过 MapStruct Converter。
6. **禁止硬编码配置**：数据库连接、Redis 地址、第三方系统密钥等均通过配置文件注入。
7. **新建表必须有 Flyway 脚本**：每新增一张表，必须同步生成对应的 Flyway 迁移 SQL。
8. **禁止修改已执行的 Flyway 脚本**：只能新增版本号更高的脚本。
9. **接口优先**：Service 与 Manager 均先定义接口（`{biz}.api` 包），再编写实现（`{biz}.api.impl` 包）。
10. **构造器注入**：所有 Bean 依赖必须使用构造器注入（`@RequiredArgsConstructor` + `private final`）。
11. **配置 POJO 放 common.config.{biz}**：可被 manager/async 引用的配置类定义在对应业务域包，注册在 `web.config.{biz}`。
12. **常量按业务域与维度拆分**：新增常量按 `{业务域}CommonConstants`（公共请求参数/签名/响应码等）、`{业务域}PathConstants`（接口 PATH）、`{业务域}{模块}Constants`（接口专有参数）三维度放入 `common.constant.{biz}` 对应类，禁止新建「大杂烩」常量类，禁止在 Common 类中混入单一接口专有参数；历史业务域常量类不强制迁移。
13. **日志以 logback-spring.xml 为准**：禁止在 yml 配置 logging.level；TraceId 由 TraceIdFilter + MDC 输出。
14. **日志前缀用中文方括号**：所有日志前缀使用 `【业务标识】`，禁止使用 `[业务标识]`。
15. **全局异常处理**：新增 Controller 时确保异常由 `GlobalExceptionHandler` 统一处理，Controller 不 catch 业务异常。
16. **事务仅限 DB**：Redis / HTTP 操作不加 `@Transactional`；含 DB 写操作的方法按第十二节显式声明。
17. **接口文档注释**：新增或修改公开 API 时，必须按第十六节为类、方法、参数补充 Javadoc，禁止无说明的裸方法签名。
18. **Git 提交说明**：创建 commit 时必须按第十七节编写提交信息，禁止使用「开发」「修改」等无意义说明。
19. **作者标识**：类级 Javadoc 的 `@author` 统一为 `hongfu_zhou@cacch.com`，见第十六节 16.2。
20. **第三方接口对接**：新增第三方接口必须遵循 `.trae/rules/java-third-party-integration.md`——Client 继承 `Abstract{业务域}Client` 复用签名/解析，响应 DTO 继承 `{业务域}BaseResponse<T>`，请求 DTO 使用 `NON_NULL`，常量三分类，并提供 `Test{业务域}Controller` 联调端点；存量接口保持现状，待后续迭代迁移。

---

## 十九、任务三步确认流程（默认工作流，强制）

**用户每次输入问题或需求后，默认按以下三步顺序执行，每一步结束必须等待用户明确确认后方可进入下一步**。三步顺序固定，不得跳步、不得合并。

### 第一步 — 问题转译

将用户的原始输入转化为结构化问题描述，输出后等待用户确认。转译结果**必须包含**：

- **目标**：用户希望达成什么
- **范围**：涉及哪些模块、哪些文件、哪些业务域
- **约束**：用户明确提出或上下文推导出的限制条件
- **验收标准**：如何判断任务完成

输出后显式请求确认，例如：「以上问题转译是否准确？确认无误请回复，我将进入下一步」。

### 第二步 — 方案输出

用户确认问题转译无误后，输出实施计划 / 解决方案。

- **本阶段只允许输出方案文本**，**严禁修改任何文件**（新建 / 编辑 / 删除均禁止）
- 方案应覆盖：改动点清单、关键实现思路、风险或权衡、验证方式
- 输出后显式请求确认，例如：「以上方案是否可行？确认后我将开始执行」

### 第三步 — 执行产出

用户确认方案没问题后，才正式输出文档或代码。

- **只有本阶段才允许写文件**
- 按方案逐项实施，每项完成可同步进度

### 判定要点

- 三步顺序固定，不得跳步、不得合并（例如不得将「问题转译」与「方案」在同一条回复中一起输出）
- 每一步结束必须显式向用户请求确认
- 用户确认方式：任意明确认可表述（「确认」「没问题」「可以」「执行」等）均视为通过；提出修改意见则停留在当前步骤修订后重新等待确认
- **例外**：仅当用户在当前任务中明确说「跳过流程」「直接做」「不用确认」时，方可按用户指示省略对应步骤
- **适用范围**：凡将产出文件 / 代码 / 文档 / 规则 / 配置修改的任务（含小改动），一律走本三步流程；用户直接下达指令式请求（如"直接做""添加到规则"）**不构成**跳过例外，唯有用户**显式说出**"跳过流程 / 直接做 / 不用确认"方可省略对应步骤
- **步骤标注**：任务回复开头须声明当前所处步骤，格式为 `【第N步 · 步骤名称】`（如 `【第一步 · 问题转译】`、`【第二步 · 方案输出】`、`【第三步 · 执行产出】`），使流程遵守情况可被用户直接核查

---

## 二十、通用编码与协作规范（贯穿全程）

以下规则贯穿任务执行全过程（尤其约束第三步「执行产出」阶段的产出质量），默认遵守。

### A. 变更纪律

- **A1 最小变更原则**：只做任务要求的事，不顺手重构、格式化无关代码。
- **A2 先读后改**：修改任何文件前必须先读取并理解上下文与现有约定。
- **A3 禁止过度设计**：不添加未要求的功能、抽象、防御性代码和多余注释。
- **A4 依赖需审批**：新增第三方依赖前说明理由并征得用户同意，优先复用已有依赖。

### B. 安全与保护

- **B1 破坏性操作红线**：不执行 force push、reset --hard、删除分支 / 文件等破坏性操作，除非用户明确要求。
- **B2 秘密保护**：不将密钥、凭证、token 写入代码、日志或提交记录。
- **B3 不主动提交**：仅当用户明确要求时才执行 git commit / push。

### C. 质量与验证

- **C1 改动后验证**：代码改动后运行相关测试 / 构建并报告结果。
- **C2 不掩盖错误**：失败时报告根因，不静默吞异常、不靠反复重试掩盖问题。

### D. 沟通协作

- **D1 不确定先问**：需求模糊时先澄清，不靠猜测推进。
- **D2 引用给出来源**：提及代码 / 文件时附可点击的文件路径与行号。
- **D3 语言跟随**：回复与代码注释语言始终跟随用户当前语言。

### E. 环境适配

- **E1 环境兼容**：命令与脚本需兼容当前 Windows / PowerShell 环境。

---

## 二十一、需求文档目录与导航规范（强制）

**适用范围**：`docs/requirements/**` 下的所有需求文档，新建与修订均适用。

### 21.1 文档骨架

```
<a id="top"></a>                      ← 首行固定：返回顶部锚点

# 需求标题

---

## 目录                               ← 位于基本信息与正文之前

- [1. 基本信息](#s1)
- [3. 需求描述](#s3)
  - [3.1 功能点](#s3-1)

---

## <a id="s1"></a>1. 基本信息
```

### 21.2 内容章节（强制）

需求文档正文必须包含以下章节，顺序与编号不得调整；无对应内容时保留章节标题并注明「无」：

| 序号 | 章节 | 必填子章节 | 必填内容 |
|------|------|-----------|----------|
| 1 | 基本信息 | — | 需求编号、需求标题、需求类型、所属系统、优先级、状态、提出人、提出日期、负责人、预计上线，以表格呈现；编号、类型、状态、优先级取值遵循 `docs/requirements/README.md` |
| 2 | 需求背景 | — | 业务背景、要解决的问题 |
| 3 | 需求描述 | 3.1 功能点、3.2 交互流程 | 功能点以表格列明序号、功能点、描述、必选/可选；交互流程描述用户操作或系统交互步骤 |
| 4 | 业务流程 | — | 完整业务流转过程 |
| 5 | 涉及系统与模块 | — | 表格列明系统、模块/接口、说明 |
| 6 | 字段映射 | — | 表格列明源字段、目标字段、类型、转换规则、备注（仅涉及数据同步时填写，否则注明「无」） |
| 7 | 技术方案 | 7.1 架构影响、7.2 数据库变更、7.3 配置变更、7.4 涉及代码 | 架构改动、DDL 或表结构变更、配置项增减、新增/修改文件清单 |
| 8 | 验收标准 | — | 表格列明验收点、验收方式、通过标准 |
| 9 | 风险与依赖 | — | 表格列明风险/依赖、影响、应对措施 |
| 10 | 变更记录 | — | 表格列明日期、修改人、修改内容 |

- 新建需求文档必须复制 `docs/requirements/_template/requirement-template.md`，不得自拟章节结构。
- 技术方案章节允许需求确认后补充，其余章节在 `draft` 状态下即须完整。

### 21.3 目录要求

- 目录标题固定为 `## 目录`，位于文档首部（标题、基本信息之前）；
- **必须展示到文档最末一级标题**：文档含 H2/H3 时目录须含 H3，含 H4 时须含 H4，不得只列一级；
- 目录项文字与标题文字完全一致（保留编号），缩进体现层级：H2 顶格、H3 缩进 2 空格、H4 缩进 4 空格；
- 每项必须为锚点链接，禁止纯文本罗列章节名。

### 21.4 锚点约定

- H2/H3/H4 标题行内嵌**显式锚点**，保证在不同 Markdown 渲染器中均可跳转：

```markdown
## <a id="s7"></a>7. 技术方案
### <a id="s7-8"></a>7.8 AI 解析适配器实现
```

- 命名规则：`s` + 章节编号，小数点替换为 `-`（如 `s7-8`）；无编号标题按出现顺序编号（`s1`、`s2`）；
- 文档首行固定 `<a id="top"></a>`，作为「返回顶部」的跳转目标。

### 21.5 返回顶部链接

- 每个**叶子章节**（无下级标题的 H2/H3/H4）末尾追加一行 `[↑ 返回顶部](#top)`；
- 含下级标题的章节不重复追加，避免打断正文阅读；
- 返回顶部链接与前后内容各保留一个空行。

### 21.6 维护要求

- 新增、重命名、删除、调整章节顺序时，必须同步更新目录、锚点与返回顶部链接；
- 目录与正文不一致视为文档缺陷，提交前必须修正；
- 参考实现：`docs/requirements/heart/integration/REQ-HEART-001-Heart订单自动化与CRM对接.md`。
