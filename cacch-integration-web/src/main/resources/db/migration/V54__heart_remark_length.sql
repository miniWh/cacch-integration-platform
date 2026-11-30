-- V54: 统一 Heart PO 备注长度口径（代码侧按 1000 截断，数据库同步放宽）
ALTER TABLE t_integration_crm_heart_po
    ALTER COLUMN remark TYPE VARCHAR(1000);

ALTER TABLE t_integration_crm_heart_po_item
    ALTER COLUMN remark TYPE VARCHAR(1000);
