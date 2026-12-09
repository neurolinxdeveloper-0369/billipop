-- Additive schema for explicit dish-to-image mapping, verification status, history, and persistent assets.
-- Preserves all existing dishes, categories, prices, recipes, and keeps inv_* table count unchanged at 30.

ALTER TABLE dishes
    ADD COLUMN IF NOT EXISTS image_url VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS image_source VARCHAR(50) DEFAULT 'NONE',
    ADD COLUMN IF NOT EXISTS image_verification_status VARCHAR(50) DEFAULT 'UNVERIFIED',
    ADD COLUMN IF NOT EXISTS image_attribution VARCHAR(500),
    ADD COLUMN IF NOT EXISTS image_checksum VARCHAR(64),
    ADD COLUMN IF NOT EXISTS image_updated_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS image_version INTEGER DEFAULT 1;

CREATE TABLE IF NOT EXISTS dish_image_assets (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL,
    dish_id BIGINT NOT NULL UNIQUE REFERENCES dishes(id) ON DELETE CASCADE,
    stored_file_path VARCHAR(500),
    content_type VARCHAR(100) NOT NULL,
    file_size BIGINT NOT NULL,
    sha256_checksum VARCHAR(64) NOT NULL,
    image_bytes BYTEA,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_dish_image_assets_company_dish ON dish_image_assets(company_id, dish_id);

CREATE TABLE IF NOT EXISTS dish_image_history (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL,
    dish_id BIGINT NOT NULL REFERENCES dishes(id) ON DELETE CASCADE,
    dish_name VARCHAR(255) NOT NULL,
    image_url VARCHAR(1000),
    image_data_url TEXT,
    stored_file_path VARCHAR(500),
    content_type VARCHAR(100),
    image_bytes BYTEA,
    image_source VARCHAR(50) NOT NULL,
    verification_status VARCHAR(50) NOT NULL,
    attribution VARCHAR(500),
    image_checksum VARCHAR(64),
    changed_by VARCHAR(255),
    change_reason VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_dish_image_history_dish ON dish_image_history(company_id, dish_id, created_at DESC);
