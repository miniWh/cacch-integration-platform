---
description: cacch-integration-platform 核心强约束（架构/分层/命名/日志/事务/依赖注入/DB 等红线）
alwaysApply: true
---

# 项目核心约束（常驻摘要）

完整细则、示例与需求文档模板见 `.trae/rules/project_rules.md`（按需加载）；冲突时以原文为准。

## 一、模块与依赖

- 模块：`common`（常量/异常/返回体/配置 POJO）← `dao`（DO/Mapper）← `service`（单聚合）← `manager`（跨聚合编排/全局事务）← `web`（Controller/配置/Converter）；`integration`（三方 Client/Adapter）仅依赖 `common`，被 service/manager 调用；`async` 依赖 manager/service，**禁止依赖 web**。
- 依赖单向：`web→manager/async→service→dao→common`、`web/manager/service→integration→common`；禁止反向与循环，跨模块只调 `{biz}.api` 接口，禁止依赖实现类。
- 分层职责：Controller 只校验+转发+`Result`；Manager 只编排+事务，禁止注入 Mapper/写单表 CRUD；Service 只做单聚合逻辑，禁止跨聚合写与跨服务事务；Mapper 只做 SQL；业务层禁止直调三方 SDK/RestTemplate。

## 二、包结构与命名

- 顶层 `com.cacch.integration`，**先按业务域 `{biz}` 小写分包再分层**：`common.constant.{biz}`、`common.config.{biz}`、`dao.entity/mapper.{biz}`、`service|manager.{biz}.api(.impl)`、`integration.{biz}.client(.dto)/adapter`、`async.{biz}.task/.consumer`、`controller.{biz}`、`convert.{biz}`、`dto.{biz}.vo/.request`、`config.{biz}`；禁止平铺顶层包。
- 命名：`{业务}DO`、`{操作}{业务}Request`、`{业务}VO`、`I{业务}Service`/`{业务}ServiceImpl`、`I{业务}Manager`/`{业务}ManagerImpl`、`{业务域}Client`、`{业务域}BaseResponse`、`{业务}Converter`、`{系统}Adapter`、正式 `{业务域}Controller` + `Test{业务域}Controller`。
- 聚合规则：一个业务域一个聚合 Client、一个 Service 接口+实现、一个正式/测试 Controller，禁止按单接口拆分；URL `/api/v1/{domain}/...`，测试 `/api/v1/test/{domain}/...`。
- 常量三分类（`common.constant.{biz}`）：`{域}PathConstants`（仅 PATH）、`{域}{模块}Constants`（枚举/默认值）、`{域}{模块}LogConstants`（`LOG_BIZ`+`buildAction`）；类 `final`+私有构造；枚举 `{域}_{属性}_{值}`。

## 三、数据库

- 表名 `t_integration_` 前缀；标准字段 `id`/`created_at`/`updated_at`/`is_deleted`；主键 `BIGINT` 雪花 `ASSIGN_ID`，禁止自增；`@TableLogic`；查询用 `LambdaQueryWrapper`。
- 只通过 Flyway 改库：`V{n}__{desc}.sql` 放 `web/src/main/resources/db/migration/`，已执行脚本禁改；仅 test 自动迁移，**prod 必须 `enabled=false`**。
- PostgreSQL 12 禁 `MERGE`，幂等写用 `INSERT ... ON CONFLICT DO UPDATE`；JSON 用 `JSONB`。

## 四、编码红线

- 转换只用 MapStruct（`@Mapper(componentModel="spring")`，放 `web.convert.{biz}`），禁止手写 setter 堆砌。
- 依赖全部构造器注入：`private final` + `@RequiredArgsConstructor`；禁止 `@Autowired`/`@Resource`/`@Inject`/Setter 注入；循环依赖优先重构，**禁止 `@Lazy` 掩盖**。
- `@ConfigurationProperties` 构造器绑定、放 `common.config.{biz}`，禁止 `@Component`/`@Data`；`@EnableConfigurationProperties` 在 `web.config.{biz}` 注册。
- 返回体只用 `Result<T>`；Controller 禁止返回裸对象、禁止 catch 业务异常；业务异常抛 `BizException(ResultCode)`；错误码 `0`/`400xx`/`500xx`/`999xx`。
- `@Transactional` 仅用于 DB；必须显式 `rollbackFor=Exception.class`、`propagation`、`readOnly`、`timeout`（写 30s/读 10s）；禁止类级/private/同类自调用/事务内远程调用/吞异常。
- 日志：`@Slf4j`，唯一配置 `logback-spring.xml`（yml 禁 `logging.*`）；前缀中文 `【业务】`；提前终止与异常路径必须 INFO；WARN 含 BizException；ERROR 附堆栈；禁打 token/secret/API Key；三方出入参走 `ThirdPartyHttpLogSupport` 脱敏。
- 缓存：Caffeine 进程内、Redis 分布式；Key `integration:{domain}:{id}`；Token TTL 略小于有效期。
- 测试：`{类}Test`/`{类}IT`，构造器注入+mock；新增 Flyway 脚本需验证。
- Javadoc：对外类/方法用中文注释并含 `@param/@return/@throws`；类级 `@author hongfu_zhou@cacch.com`。
- 生成前先定模块与 `{biz}`；Service/Manager 先接口后实现；新表同步 Flyway；禁止硬编码连接串/密钥。

## 五、三方对接与告警

- 新增三方接口必须遵循 `java-third-party-integration.md`：Client 继承 `Abstract{业务域}Client`、响应继承 `{业务域}BaseResponse<T>`、请求 DTO `NON_NULL`、常量三分类、提供 `Test{业务域}Controller`；存量保持现状不强制迁移。
- 接口异常告警必须遵循 `java-integration-exception-alert.md`：Client 转 `BizException` → Service（ERROR 日志 + `publishEvent` + 原样重抛）→ Manager 监听器经 `IWeComWebhookManager` 发送；Service 禁止直连告警通道。
