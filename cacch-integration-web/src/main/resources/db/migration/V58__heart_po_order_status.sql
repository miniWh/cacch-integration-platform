-- Heart 客户 PO 主表新增在线表格业务状态与建单时间
--   order_status     ：「待建订单」订单状态（待确认/已确认/建单处理/已建单/建单失败）
--   order_created_at ：建单成功时间，订单提交接口回写在线表格「建单时间」列
ALTER TABLE t_integration_crm_heart_po
    ADD COLUMN IF NOT EXISTS order_status     VARCHAR(16),
    ADD COLUMN IF NOT EXISTS order_created_at TIMESTAMP;

COMMENT ON COLUMN t_integration_crm_heart_po.order_status IS '在线表格订单状态：待确认/已确认/建单处理/已建单/建单失败';

COMMENT ON COLUMN t_integration_crm_heart_po.order_created_at IS '建单成功时间';
