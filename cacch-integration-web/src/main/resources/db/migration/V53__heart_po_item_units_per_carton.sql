-- V53: Heart PO 明细新增单箱量（AI 解析值，用于「箱数 × 单箱量 = 升数」校验）
ALTER TABLE t_integration_crm_heart_po_item
    ADD COLUMN IF NOT EXISTS units_per_carton NUMERIC(18, 4);

COMMENT ON COLUMN t_integration_crm_heart_po_item.units_per_carton IS '单箱量（L/箱）';
