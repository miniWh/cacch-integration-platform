-- ============================================================================
-- V68 部门事件投递明细增加下游接口请求 / 响应留档
--   目的：观察期仅记录将下发的请求参数，用于与企微侧部门实际参数比对，
--         确认平台构造的 id / parentid 是否与 iHR 部门编号一致
--   说明：观察期不调用企微接口，response_body 预留，恢复调用后回填
-- ============================================================================

ALTER TABLE mdm_dept_event_delivery
    ADD COLUMN IF NOT EXISTS request_body  JSONB,
    ADD COLUMN IF NOT EXISTS response_body JSONB;

COMMENT ON COLUMN mdm_dept_event_delivery.request_body  IS '下游接口请求参数';
COMMENT ON COLUMN mdm_dept_event_delivery.response_body IS '下游接口响应参数';
