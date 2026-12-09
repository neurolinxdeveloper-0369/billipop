-- Separate reversible demo-inventory overlay columns on inv_materials (never alters actual current_stock or purchase_price)

ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_mode_enabled BOOLEAN DEFAULT FALSE;
ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_stock_qty NUMERIC(14, 4);
ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_reorder_level NUMERIC(14, 4);
ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_target_stock NUMERIC(14, 4);
ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_unit_price NUMERIC(14, 4);
ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_notes VARCHAR(300);

UPDATE inv_materials SET demo_mode_enabled = FALSE WHERE demo_mode_enabled IS NULL;
