-- =============================================================================
-- Billipop POS - Storage Management Enhancements Migration
-- Version: V2026_12_04_03
-- =============================================================================

ALTER TABLE inv_storage_locations
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(60),
    ADD COLUMN IF NOT EXISTS parent_id BIGINT REFERENCES inv_storage_locations(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS temperature_range VARCHAR(80),
    ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_inv_storage_locations_parent
    ON inv_storage_locations(parent_id);

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_storage_loc_code_scope
    ON inv_storage_locations(company_id, COALESCE(branch_id, -1), LOWER(location_code))
    WHERE location_code IS NOT NULL AND TRIM(location_code) <> '' AND is_archived = FALSE;

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_storage_loc_barcode_company
    ON inv_storage_locations(company_id, LOWER(barcode))
    WHERE barcode IS NOT NULL AND TRIM(barcode) <> '' AND is_archived = FALSE;

ALTER TABLE inv_stock_transfers
    ADD COLUMN IF NOT EXISTS transfer_date DATE,
    ADD COLUMN IF NOT EXISTS reason VARCHAR(160),
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(120);

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_stock_transfer_idempotency
    ON inv_stock_transfers(company_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL AND TRIM(idempotency_key) <> '';
