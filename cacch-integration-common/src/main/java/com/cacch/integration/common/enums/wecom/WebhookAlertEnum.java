package com.cacch.integration.common.enums.wecom;

import lombok.Getter;

/**
 * 企微 Webhook 告警类型 — 集中维护各业务告警的业务域、标题、默认对象、去重类型与 @ 策略
 *
 * <p>新增告警只需在此登记一个常量，调用方仅传入动态提示信息（对象、上下文、错误等），
 * 不再重复书写业务域、标题与去重类型。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public enum WebhookAlertEnum {

    /**
     * 待办回写智能表格定时任务
     */
    MEETING_TODO_SYNC("meeting", "定时同步任务异常", "待办回写", "task", true),
    /**
     * 会议行同步与建会定时任务
     */
    MEETING_ROW_SYNC("meeting", "定时同步任务异常", "会议行同步与建会", "task", true),
    /**
     * 会议纪要拉取与待办解析定时任务
     */
    MEETING_MINUTES_SYNC("meeting", "定时同步任务异常", "纪要拉取与待办解析", "task", true),
    /**
     * 企微会议详情反向同步定时任务
     */
    MEETING_REVERSE_SYNC("meeting", "定时同步任务异常", "企微会议详情反向同步", "task", true),
    /**
     * 总控表扫描定时任务
     */
    MEETING_MASTER_SCAN("meeting", "定时同步任务异常", "总控表扫描", "task", true),
    /**
     * 智能表格扫描建会批次异常
     */
    MEETING_TABLE_SCAN("meeting", "智能表格扫描建会异常", "智能表格扫描建会", "table", false),
    /**
     * CRM 订单采集入库定时任务
     */
    CRM_ORDER_COLLECT("crm", "定时同步任务异常", "CRM订单采集入库", "task", true),
    /**
     * CRM 订单 OA 表单同步定时任务
     */
    CRM_ORDER_OA_SYNC_TASK("crm", "定时同步任务异常", "CRM订单OA表单同步", "task", true),
    /**
     * CRM 订单明细 OA 同步失败
     */
    CRM_ORDER_OA_SYNC_FAILED("crm", "CRM订单OA同步失败需人工介入", "CRM订单明细", "crm-oa-sync", true),
    /**
     * 共享盘目录治理定时任务
     */
    OA_SHARE_DIR_PROVISION_TASK("oa", "定时目录治理任务异常", "共享盘目录治理", "task", true),
    /**
     * 共享盘目录治理：SMB 不可用
     */
    OA_SHARE_DIR_SMB_UNAVAILABLE("oa", "共享盘目录治理：SMB 不可用", "目录治理任务终止",
            "oa-share-dir-provision-smb", false),
    /**
     * 共享盘目录治理：非空目录跳过删除
     */
    OA_SHARE_DIR_NOT_EMPTY("oa", "共享盘目录治理：非空目录跳过删除", "非空目录已跳过删除",
            "oa-share-dir-provision-not-empty", false),
    /**
     * 共享盘目录治理：存在失败记录
     */
    OA_SHARE_DIR_PROVISION_FAILED("oa", "共享盘目录治理：存在失败记录", "目录治理记录处理失败",
            "oa-share-dir-provision-failed", true),
    /**
     * 国内登记报告附件同步定时任务
     */
    OA_REG_ATTACHMENT_SYNC_TASK("oa", "定时同步任务异常", "国内登记报告附件同步", "task", true),
    /**
     * 国内登记报告附件同步失败需人工介入
     */
    OA_REG_ATTACHMENT_FAILED("oa", "国内登记报告附件同步失败需人工介入", "附件同步",
            "oa-reg-attachment-sync", true),
    /**
     * Moka 人员推送对账失败
     */
    MOKA_PERSON_RECONCILE("moka", "Moka 人员推送对账失败", "pushToMoka", "moka-person-reconcile", true),
    /**
     * Heart 邮件拉取任务异常
     */
    HEART_MAIL_PULL_TASK("heart", "Heart 邮件拉取任务异常", "邮件拉取入库", "task", true),
    /**
     * Heart 邮件解析任务异常
     */
    HEART_MAIL_PARSE_TASK("heart", "Heart 邮件解析任务异常", "邮件解析", "task", true),
    /**
     * Heart 单封邮件入库失败需人工介入
     */
    HEART_MAIL_SAVE_FAILED("heart", "Heart 邮件入库失败需人工介入", "邮件入库",
            "heart-mail-save", false),
    /**
     * Heart 单封邮件解析失败需人工介入
     */
    HEART_MAIL_PARSE_FAILED("heart", "Heart 邮件解析失败需人工介入", "邮件解析",
            "heart-mail-parse", false),
    /**
     * Heart PO 转人工需处理
     */
    HEART_PO_MANUAL_REVIEW("heart", "Heart PO 转人工需处理", "PO 处理", "heart-po-manual", true),
    /**
     * Heart PO 建单失败需人工介入
     */
    HEART_PO_CREATE_FAILED("heart", "Heart 建单失败需人工介入", "PO 建单", "heart-po-create", true),
    /**
     * Heart PO 流程阶段异常（校验 / 建单阶段）
     */
    HEART_PO_FLOW_TASK("heart", "Heart PO 流程异常", "PO 流程", "heart-po-flow", true),
    /**
     * Heart 待建订单表格读取失败需人工介入
     */
    HEART_PO_SHEET_READ_FAILED("heart", "Heart 待建订单表格读取失败需人工介入", "待建订单表格读取", "heart-sheet-read", true),
    /**
     * Heart USD汇率获取失败需人工介入
     */
    HEART_USD_EXCHANGE_RATE_MISSING("heart", "Heart USD汇率获取失败需人工介入", "USD毛利", "heart-usd-exchange-rate", true),
    /**
     * Heart CAC PO 号分配异常需人工处理
     */
    HEART_CAC_PO_ASSIGN_FAILED("heart", "Heart CAC PO号分配异常需人工处理", "CAC PO号分配", "heart-cac-po-assign", true),
    /**
     * Heart 待建订单表格回写或搬移失败需人工介入
     */
    HEART_PO_SHEET_WRITE_FAILED("heart", "Heart 待建订单表格回写失败需人工介入", "待建订单表格回写", "heart-po-sheet-write", true),
    /**
     * Heart PO 物料编码解析失败（CRM 商品查询异常），本 PO 下一轮自动重试
     */
    HEART_PO_PD_CODE_RESOLVE_FAILED("heart", "Heart PO 物料编码解析失败", "PO 物料编码解析", "heart-po-pd-code", true),
    /**
     * 人员增量 Pull 阶段异常
     */
    MDM_EMP_PULL("mdm", "人员增量 Pull 异常", "iHR增量Pull入队", "人员主数据拉取", true),
    /**
     * 人员增量 Process 阶段异常
     */
    MDM_EMP_PROCESS("mdm", "人员增量 Process 异常", "iHR增量Process落库", "人员主数据处理", true),
    /**
     * 人员增量 Process 阶段部分失败
     */
    MDM_EMP_PROCESS_PARTIAL("mdm", "人员增量 Process 部分失败", "iHR增量Process落库", "人员主数据处理", true),
    /**
     * 用友 NC Token 获取失败
     */
    NC_TOKEN_FAILED("nc", "用友NC Token获取失败", "NC Token获取", "nc-token", true),
    /**
     * 用友 NC 视图查询失败
     */
    NC_VIEW_QUERY_FAILED("nc", "用友NC视图查询失败", "NC视图查询", "nc-view", true),
    /**
     * 企微智能表格文档创建失败
     */
    WECOM_DOC_CREATE_FAILED("wecom", "企微智能表格创建失败", "智能表格文档创建", "wecom-doc-create", true),
    /**
     * 企微在线表格查询失败
     */
    WECOM_SHEET_QUERY_FAILED("wecom", "企微在线表格查询失败", "在线表格查询", "wecom-sheet-query", true),
    /**
     * 企微在线表格文档创建失败
     */
    WECOM_SHEET_CREATE_FAILED("wecom", "企微在线表格创建失败", "在线表格文档创建", "wecom-sheet-create", true),
    /**
     * 手动测试告警（仅联调使用）
     */
    WEBHOOK_MANUAL_TEST("platform", "手动测试告警", "Webhook 连通性测试", "manual", false);

    /**
     * 业务域标识，如 meeting、crm
     */
    private final String biz;

    /**
     * 告警标题
     */
    private final String title;

    /**
     * 默认告警对象，调用方可覆盖
     */
    private final String defaultSubject;

    /**
     * 去重类型前缀，为空表示不去重
     */
    private final String dedupType;

    /**
     * 默认是否 @ 配置中的手机号
     */
    private final boolean mention;

    WebhookAlertEnum(String biz, String title, String defaultSubject, String dedupType, boolean mention) {
        this.biz = biz;
        this.title = title;
        this.defaultSubject = defaultSubject;
        this.dedupType = dedupType;
        this.mention = mention;
    }
}
