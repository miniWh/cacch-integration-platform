-- =============================================
-- V55: Heart 邮件解析失败状态显式化（REQ-HEART-001 F2 优化）
--   用途：解析失败不再复用拉取失败的 FAILED 状态，改用 PARSE_FAILED，
--        避免与拉取链路重试语义混淆；超过最大重试次数转 MANUAL_REVIEW。
--   说明：解析查询按 (process_status, retry_count, id) 过滤与排序，
--        已有 idx_heart_mail_status 覆盖前缀，本次仅补充列注释。
-- =============================================

COMMENT ON COLUMN t_integration_heart_mail.process_status IS
    '流程状态：MAIL_RECEIVED/SKIP/FAILED/PARSE_FAILED/MANUAL_REVIEW/PARSED';
