-- V56: Heart PO 主表新增客户信用余额（建单前实时查询 NC 视图 V_QC_cus_credit.nbalancemny）
ALTER TABLE t_integration_crm_heart_po
    ADD COLUMN IF NOT EXISTS customer_balance NUMERIC(18, 2);

COMMENT ON COLUMN t_integration_crm_heart_po.customer_balance IS '客户信用余额';
