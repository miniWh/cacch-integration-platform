-- Heart 客户 PO 主表新增包干费拆分金额
--   ait_package_fee：提交 CRM 新增合同时包干费（费用类型 8335140024167817834）的 AIT 金额；
--   jyx_booking_fee：提交 CRM 新增合同时订舱费（费用类型 4686499693079512310）的 JYX 金额；
--   两者之和等于表格口径的包干费总额，仅落库记录，不改动在线表格展示。
ALTER TABLE t_integration_crm_heart_po
    ADD COLUMN IF NOT EXISTS ait_package_fee NUMERIC(18, 4);

ALTER TABLE t_integration_crm_heart_po
    ADD COLUMN IF NOT EXISTS jyx_booking_fee NUMERIC(18, 4);

COMMENT ON COLUMN t_integration_crm_heart_po.ait_package_fee IS '包干费 AIT 拆分金额';
COMMENT ON COLUMN t_integration_crm_heart_po.jyx_booking_fee IS '订舱费 JYX 拆分金额';
