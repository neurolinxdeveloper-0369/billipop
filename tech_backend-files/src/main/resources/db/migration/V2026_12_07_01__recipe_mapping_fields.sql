-- =============================================================================
-- Billipop POS - Recipe Mapping Ingredient Fields Migration
-- Version: V2026_12_07_01
-- =============================================================================

ALTER TABLE inv_recipe_items
    ADD COLUMN IF NOT EXISTS quantity_per_serving NUMERIC(14,4),
    ADD COLUMN IF NOT EXISTS prep_loss_percent NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS preparation_notes VARCHAR(300);
