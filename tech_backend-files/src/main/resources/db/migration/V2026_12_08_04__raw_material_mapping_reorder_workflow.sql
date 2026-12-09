-- Schema enhancements for automatic raw material extraction, recipe mapping, PO suggestions, and goods receiving QA

ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS ingredient_aliases VARCHAR(1000);
ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS mapping_status VARCHAR(40) DEFAULT 'MAPPED';
ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS mapping_note VARCHAR(300);
ALTER TABLE inv_purchase_orders ADD COLUMN IF NOT EXISTS calculation_summary VARCHAR(1000);
ALTER TABLE inv_goods_receipt_items ADD COLUMN IF NOT EXISTS accepted_qty NUMERIC(14, 4);
ALTER TABLE inv_goods_receipt_items ADD COLUMN IF NOT EXISTS rejected_qty NUMERIC(14, 4) DEFAULT 0;
ALTER TABLE inv_goods_receipt_items ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(300);

UPDATE inv_recipe_items SET mapping_status = CASE WHEN material_id IS NOT NULL THEN 'MAPPED' ELSE 'NEEDS_MAPPING' END WHERE mapping_status IS NULL;
