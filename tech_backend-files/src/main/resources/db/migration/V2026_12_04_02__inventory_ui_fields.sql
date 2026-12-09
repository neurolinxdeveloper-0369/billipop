-- =============================================================================
-- Billipop POS - Additive Inventory UI Fields Migration
-- Version: V2026_12_04_02
-- =============================================================================

ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS description VARCHAR(500);
ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS purchase_price NUMERIC(14,4) NOT NULL DEFAULT 0.0000;
ALTER TABLE inv_storage_locations ADD COLUMN IF NOT EXISTS barcode VARCHAR(100);
