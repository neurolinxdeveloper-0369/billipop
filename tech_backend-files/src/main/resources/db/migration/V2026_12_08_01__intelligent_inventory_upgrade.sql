-- =============================================================================
-- Billipop POS - Intelligent Inventory & Production Automation Upgrade
-- Version: V2026_12_08_01 (Additive & Idempotent)
-- Preserves all existing POS, menu, company, branch, and inventory data.
-- =============================================================================

-- 1. Additive columns on existing inv_* tables
ALTER TABLE inv_materials
    ADD COLUMN IF NOT EXISTS target_stock NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    ADD COLUMN IF NOT EXISTS allocation_strategy VARCHAR(20) NOT NULL DEFAULT 'FEFO',
    ADD COLUMN IF NOT EXISTS expiry_tracking BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS shelf_life_days INTEGER,
    ADD COLUMN IF NOT EXISTS min_order_qty NUMERIC(14,4) NOT NULL DEFAULT 1.0000,
    ADD COLUMN IF NOT EXISTS lead_time_days INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS acceptable_variance_percent NUMERIC(6,2) NOT NULL DEFAULT 5.00,
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE inv_location_stocks
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE inv_stock_batches
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE inv_recipes
    ADD COLUMN IF NOT EXISTS yield_unit VARCHAR(40) NOT NULL DEFAULT 'servings',
    ADD COLUMN IF NOT EXISTS consumption_mode VARCHAR(30) NOT NULL DEFAULT 'MADE_TO_ORDER',
    ADD COLUMN IF NOT EXISTS current_version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(160);

ALTER TABLE inv_recipe_items
    ADD COLUMN IF NOT EXISTS acceptable_variance_percent NUMERIC(6,2);

ALTER TABLE inv_production_batches
    ADD COLUMN IF NOT EXISTS yield_unit VARCHAR(40) NOT NULL DEFAULT 'servings',
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(160),
    ADD COLUMN IF NOT EXISTS started_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS confirmed_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS finished_location_id BIGINT,
    ADD COLUMN IF NOT EXISTS expected_total_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS actual_total_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS total_variance_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_production_batch_idempotency
    ON inv_production_batches(company_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL AND TRIM(idempotency_key) <> '';

ALTER TABLE inv_production_batch_items
    ADD COLUMN IF NOT EXISTS expected_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    ADD COLUMN IF NOT EXISTS actual_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    ADD COLUMN IF NOT EXISTS variance_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    ADD COLUMN IF NOT EXISTS variance_percent NUMERIC(8,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS variance_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS waste_reason VARCHAR(40);

ALTER TABLE inv_waste_entries
    ADD COLUMN IF NOT EXISTS entry_classification VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED_WASTE',
    ADD COLUMN IF NOT EXISTS review_status VARCHAR(30) NOT NULL DEFAULT 'APPROVED',
    ADD COLUMN IF NOT EXISTS production_batch_id BIGINT,
    ADD COLUMN IF NOT EXISTS expected_qty NUMERIC(14,4),
    ADD COLUMN IF NOT EXISTS actual_qty NUMERIC(14,4),
    ADD COLUMN IF NOT EXISTS variance_percent NUMERIC(8,2),
    ADD COLUMN IF NOT EXISTS reviewed_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS review_notes VARCHAR(500);

ALTER TABLE inv_vendors
    ADD COLUMN IF NOT EXISTS whatsapp_number VARCHAR(40),
    ADD COLUMN IF NOT EXISTS whatsapp_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS lead_time_days INTEGER NOT NULL DEFAULT 2;

ALTER TABLE inv_purchase_orders
    ADD COLUMN IF NOT EXISTS submitted_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS approved_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS rejected_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS rejected_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS revision_number INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS auto_generated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(160),
    ADD COLUMN IF NOT EXISTS whatsapp_status VARCHAR(30),
    ADD COLUMN IF NOT EXISTS whatsapp_sent_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_po_idempotency
    ON inv_purchase_orders(company_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL AND TRIM(idempotency_key) <> '';

ALTER TABLE inv_goods_receipts
    ADD COLUMN IF NOT EXISTS vendor_invoice_id BIGINT,
    ADD COLUMN IF NOT EXISTS invoice_number VARCHAR(120),
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(160);

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_grn_idempotency
    ON inv_goods_receipts(company_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL AND TRIM(idempotency_key) <> '';

ALTER TABLE inv_stock_movements
    ADD COLUMN IF NOT EXISTS balance_before NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    ADD COLUMN IF NOT EXISTS unit VARCHAR(40),
    ADD COLUMN IF NOT EXISTS reason VARCHAR(200);

-- 2. New inv_* tables (8 tables -> total 30 inv_* tables)
CREATE TABLE IF NOT EXISTS inv_recipe_versions (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    recipe_id BIGINT NOT NULL REFERENCES inv_recipes(id),
    dish_id BIGINT NOT NULL REFERENCES dishes(id),
    version_number INTEGER NOT NULL DEFAULT 1,
    yield_quantity NUMERIC(14,4) NOT NULL DEFAULT 1.0000,
    yield_unit VARCHAR(40) NOT NULL DEFAULT 'servings',
    consumption_mode VARCHAR(30) NOT NULL DEFAULT 'MADE_TO_ORDER',
    total_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    change_summary VARCHAR(500),
    snapshot_json TEXT,
    edited_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_dish_stocks (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    dish_id BIGINT NOT NULL REFERENCES dishes(id),
    quantity NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    unit VARCHAR(40) NOT NULL DEFAULT 'servings',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_dish_stock_scope
    ON inv_dish_stocks(company_id, COALESCE(branch_id, -1), dish_id);

CREATE TABLE IF NOT EXISTS inv_production_variances (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    production_batch_id BIGINT NOT NULL REFERENCES inv_production_batches(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    location_id BIGINT REFERENCES inv_storage_locations(id),
    expected_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    actual_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    variance_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    variance_percent NUMERIC(8,2) NOT NULL DEFAULT 0.00,
    variance_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    acceptable_limit_percent NUMERIC(6,2) NOT NULL DEFAULT 5.00,
    classification VARCHAR(30) NOT NULL DEFAULT 'UNEXPLAINED_VARIANCE',
    waste_reason VARCHAR(40),
    review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING_REVIEW',
    notes VARCHAR(500),
    submitted_by VARCHAR(160),
    reviewed_by VARCHAR(160),
    reviewed_at TIMESTAMP,
    review_notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_po_histories (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    purchase_order_id BIGINT NOT NULL REFERENCES inv_purchase_orders(id),
    action VARCHAR(40) NOT NULL,
    from_status VARCHAR(30),
    to_status VARCHAR(30),
    actor VARCHAR(160),
    notes VARCHAR(500),
    snapshot_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_whatsapp_logs (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    purchase_order_id BIGINT NOT NULL REFERENCES inv_purchase_orders(id),
    vendor_id BIGINT NOT NULL REFERENCES inv_vendors(id),
    recipient_phone VARCHAR(40) NOT NULL,
    message_body TEXT NOT NULL,
    provider VARCHAR(40) NOT NULL DEFAULT 'WHATSAPP_CLOUD_API',
    provider_message_id VARCHAR(160),
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    error_message VARCHAR(500),
    retry_count INTEGER NOT NULL DEFAULT 0,
    sent_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at TIMESTAMP,
    delivered_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_vendor_invoices (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    vendor_id BIGINT REFERENCES inv_vendors(id),
    purchase_order_id BIGINT REFERENCES inv_purchase_orders(id),
    invoice_number VARCHAR(120),
    invoice_date DATE,
    extracted_vendor_name VARCHAR(160),
    extracted_gstin VARCHAR(40),
    subtotal_amount NUMERIC(14,2) DEFAULT 0.00,
    tax_amount NUMERIC(14,2) DEFAULT 0.00,
    other_charges NUMERIC(14,2) DEFAULT 0.00,
    total_amount NUMERIC(14,2) DEFAULT 0.00,
    po_total_amount NUMERIC(14,2) DEFAULT 0.00,
    tax_difference NUMERIC(14,2) DEFAULT 0.00,
    verification_mode VARCHAR(20) NOT NULL DEFAULT 'AUTOMATIC',
    status VARCHAR(30) NOT NULL DEFAULT 'PARSED',
    original_filename VARCHAR(255),
    content_type VARCHAR(100),
    file_size BIGINT,
    stored_file_path VARCHAR(500),
    file_sha256 VARCHAR(128),
    raw_ocr_text TEXT,
    discrepancy_summary TEXT,
    uploaded_by VARCHAR(160),
    verified_by VARCHAR(160),
    verified_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_vendor_invoice_dup
    ON inv_vendor_invoices(company_id, vendor_id, LOWER(invoice_number))
    WHERE vendor_id IS NOT NULL AND invoice_number IS NOT NULL AND TRIM(invoice_number) <> '';

CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_vendor_invoice_hash
    ON inv_vendor_invoices(company_id, file_sha256)
    WHERE file_sha256 IS NOT NULL AND TRIM(file_sha256) <> '';

CREATE TABLE IF NOT EXISTS inv_vendor_invoice_items (
    id BIGSERIAL PRIMARY KEY,
    vendor_invoice_id BIGINT NOT NULL REFERENCES inv_vendor_invoices(id) ON DELETE CASCADE,
    material_id BIGINT REFERENCES inv_materials(id),
    extracted_description VARCHAR(250) NOT NULL,
    po_qty NUMERIC(14,4) DEFAULT 0.0000,
    invoice_qty NUMERIC(14,4) DEFAULT 0.0000,
    received_qty NUMERIC(14,4) DEFAULT 0.0000,
    difference_qty NUMERIC(14,4) DEFAULT 0.0000,
    unit VARCHAR(40),
    po_unit_price NUMERIC(14,4) DEFAULT 0.0000,
    invoice_unit_price NUMERIC(14,4) DEFAULT 0.0000,
    line_total NUMERIC(14,2) DEFAULT 0.00,
    match_status VARCHAR(30) NOT NULL DEFAULT 'UNMATCHED',
    manually_mapped BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS inv_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    module VARCHAR(60) NOT NULL,
    action VARCHAR(60) NOT NULL,
    entity_type VARCHAR(60),
    entity_id BIGINT,
    actor VARCHAR(160) NOT NULL,
    actor_role VARCHAR(80),
    summary VARCHAR(500),
    before_state TEXT,
    after_state TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_inv_audit_logs_company ON inv_audit_logs(company_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_inv_prod_variances_company ON inv_production_variances(company_id, review_status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_inv_whatsapp_logs_po ON inv_whatsapp_logs(company_id, purchase_order_id, created_at DESC);
