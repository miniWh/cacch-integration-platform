-- Heart 客户 PO 主表新增 CRM 合同 PO 号
--   crm_po_no：建单前置阶段调用勤策自定义对象取号接口生成的流水号，写入 CRM 新增合同；
--   cac_po_no：在线表格「CAC PO源」分配的人工号码，仅落库记录，不进 CRM 报文。
ALTER TABLE t_integration_crm_heart_po
    ADD COLUMN IF NOT EXISTS crm_po_no VARCHAR(64);

COMMENT ON COLUMN t_integration_crm_heart_po.crm_po_no IS 'CRM 合同 PO 号';
COMMENT ON COLUMN t_integration_crm_heart_po.cac_po_no IS '在线表格分配的 CAC PO 号';
