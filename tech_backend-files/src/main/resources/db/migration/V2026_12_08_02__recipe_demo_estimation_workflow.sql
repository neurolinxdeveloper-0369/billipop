-- Safe, additive migration for estimated demo recipes, nullable unmapped ingredient drafts,
-- illustrative demo unit prices, and explicit recipe approval workflow.

ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS recipe_status VARCHAR(40) DEFAULT 'APPROVED_OPERATIONAL';
ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS is_demo_estimate BOOLEAN DEFAULT FALSE;
ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS reviewed_by VARCHAR(160);
ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP;
ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS approved_by VARCHAR(160);
ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS approved_at TIMESTAMP;

UPDATE inv_recipes SET recipe_status = 'APPROVED_OPERATIONAL' WHERE recipe_status IS NULL;
UPDATE inv_recipes SET is_demo_estimate = FALSE WHERE is_demo_estimate IS NULL;

ALTER TABLE inv_recipe_items ALTER COLUMN material_id DROP NOT NULL;
ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS ingredient_name VARCHAR(160);
ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS estimated_unit_price NUMERIC(14, 4);
ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS price_source VARCHAR(40) DEFAULT 'ACTUAL_COST';
