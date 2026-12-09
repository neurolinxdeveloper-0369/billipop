-- =============================================================================
-- Billipop POS - Fresh Modular Inventory Schema (Additive & Idempotent)
-- Version: V2026_12_04_01
-- Preserves all existing POS, auth, menu, and company tables.
-- =============================================================================

CREATE TABLE IF NOT EXISTS inv_material_categories (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_storage_locations (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    name VARCHAR(120) NOT NULL,
    zone_type VARCHAR(60) NOT NULL DEFAULT 'DRY',
    capacity_limit NUMERIC(14,4),
    capacity_unit VARCHAR(40),
    description VARCHAR(500),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_vendors (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    name VARCHAR(160) NOT NULL,
    contact_person VARCHAR(120),
    phone VARCHAR(40),
    email VARCHAR(160),
    address VARCHAR(500),
    gst_number VARCHAR(40),
    payment_terms VARCHAR(120),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_materials (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    category_id BIGINT REFERENCES inv_material_categories(id),
    default_vendor_id BIGINT REFERENCES inv_vendors(id),
    default_location_id BIGINT REFERENCES inv_storage_locations(id),
    name VARCHAR(160) NOT NULL,
    sku VARCHAR(80),
    barcode VARCHAR(100),
    purchase_unit VARCHAR(40) NOT NULL,
    consumption_unit VARCHAR(40) NOT NULL,
    conversion_factor NUMERIC(14,4) NOT NULL DEFAULT 1.0000,
    current_stock NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    minimum_stock NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    reorder_level NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    average_cost NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_location_stocks (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    quantity NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_inv_location_material UNIQUE (location_id, material_id)
);

CREATE TABLE IF NOT EXISTS inv_stock_batches (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    batch_number VARCHAR(80) NOT NULL,
    initial_qty NUMERIC(14,4) NOT NULL,
    remaining_qty NUMERIC(14,4) NOT NULL,
    unit_cost NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    expiry_date DATE,
    received_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_stock_transfers (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    transfer_number VARCHAR(80) NOT NULL,
    from_location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    to_location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED',
    notes VARCHAR(500),
    created_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_stock_transfer_items (
    id BIGSERIAL PRIMARY KEY,
    transfer_id BIGINT NOT NULL REFERENCES inv_stock_transfers(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    quantity NUMERIC(14,4) NOT NULL
);

CREATE TABLE IF NOT EXISTS inv_recipes (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    dish_id BIGINT NOT NULL REFERENCES dishes(id),
    yield_quantity NUMERIC(14,4) NOT NULL DEFAULT 1.0000,
    notes VARCHAR(500),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_recipe_items (
    id BIGSERIAL PRIMARY KEY,
    recipe_id BIGINT NOT NULL REFERENCES inv_recipes(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    quantity NUMERIC(14,4) NOT NULL,
    unit VARCHAR(40) NOT NULL
);

CREATE TABLE IF NOT EXISTS inv_vendor_material_prices (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    vendor_id BIGINT NOT NULL REFERENCES inv_vendors(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    unit_price NUMERIC(14,4) NOT NULL,
    purchase_unit VARCHAR(40) NOT NULL,
    last_updated TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_inv_vendor_material UNIQUE (vendor_id, material_id)
);

CREATE TABLE IF NOT EXISTS inv_purchase_orders (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    po_number VARCHAR(80) NOT NULL,
    vendor_id BIGINT NOT NULL REFERENCES inv_vendors(id),
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    total_amount NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    expected_date DATE,
    notes VARCHAR(500),
    created_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_purchase_order_items (
    id BIGSERIAL PRIMARY KEY,
    purchase_order_id BIGINT NOT NULL REFERENCES inv_purchase_orders(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    ordered_qty NUMERIC(14,4) NOT NULL,
    received_qty NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    unit_price NUMERIC(14,4) NOT NULL,
    line_total NUMERIC(14,2) NOT NULL
);

CREATE TABLE IF NOT EXISTS inv_goods_receipts (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    grn_number VARCHAR(80) NOT NULL,
    purchase_order_id BIGINT REFERENCES inv_purchase_orders(id),
    vendor_id BIGINT NOT NULL REFERENCES inv_vendors(id),
    location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    total_amount NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    notes VARCHAR(500),
    received_by VARCHAR(160),
    received_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_goods_receipt_items (
    id BIGSERIAL PRIMARY KEY,
    goods_receipt_id BIGINT NOT NULL REFERENCES inv_goods_receipts(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    received_qty NUMERIC(14,4) NOT NULL,
    converted_qty NUMERIC(14,4) NOT NULL,
    unit_cost NUMERIC(14,4) NOT NULL,
    batch_number VARCHAR(80) NOT NULL,
    expiry_date DATE
);

CREATE TABLE IF NOT EXISTS inv_vendor_payments (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    vendor_id BIGINT NOT NULL REFERENCES inv_vendors(id),
    purchase_order_id BIGINT REFERENCES inv_purchase_orders(id),
    amount NUMERIC(14,2) NOT NULL,
    payment_method VARCHAR(40) NOT NULL DEFAULT 'BANK_TRANSFER',
    reference_number VARCHAR(100),
    payment_date DATE NOT NULL DEFAULT CURRENT_DATE,
    notes VARCHAR(500)
);

CREATE TABLE IF NOT EXISTS inv_production_batches (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    batch_number VARCHAR(80) NOT NULL,
    recipe_id BIGINT NOT NULL REFERENCES inv_recipes(id),
    dish_id BIGINT NOT NULL REFERENCES dishes(id),
    planned_qty NUMERIC(14,4) NOT NULL,
    produced_qty NUMERIC(14,4) NOT NULL,
    total_material_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED',
    notes VARCHAR(500),
    created_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    cancelled_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_production_batch_items (
    id BIGSERIAL PRIMARY KEY,
    production_batch_id BIGINT NOT NULL REFERENCES inv_production_batches(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    quantity_deducted NUMERIC(14,4) NOT NULL,
    unit_cost NUMERIC(14,4) NOT NULL,
    line_cost NUMERIC(14,2) NOT NULL
);

CREATE TABLE IF NOT EXISTS inv_waste_entries (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    quantity NUMERIC(14,4) NOT NULL,
    reason VARCHAR(40) NOT NULL,
    cost_impact NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    notes VARCHAR(500),
    recorded_by VARCHAR(160),
    recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_stock_audits (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    audit_number VARCHAR(80) NOT NULL,
    location_id BIGINT NOT NULL REFERENCES inv_storage_locations(id),
    status VARCHAR(30) NOT NULL DEFAULT 'APPLIED',
    notes VARCHAR(500),
    created_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inv_stock_audit_items (
    id BIGSERIAL PRIMARY KEY,
    audit_id BIGINT NOT NULL REFERENCES inv_stock_audits(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    system_qty NUMERIC(14,4) NOT NULL,
    counted_qty NUMERIC(14,4) NOT NULL,
    variance_qty NUMERIC(14,4) NOT NULL,
    cost_variance NUMERIC(14,2) NOT NULL DEFAULT 0.00
);

CREATE TABLE IF NOT EXISTS inv_stock_movements (
    id BIGSERIAL PRIMARY KEY,
    company_id BIGINT NOT NULL REFERENCES companies(id),
    branch_id BIGINT REFERENCES branches(id),
    material_id BIGINT NOT NULL REFERENCES inv_materials(id),
    location_id BIGINT REFERENCES inv_storage_locations(id),
    batch_id BIGINT REFERENCES inv_stock_batches(id),
    movement_type VARCHAR(40) NOT NULL,
    quantity_delta NUMERIC(14,4) NOT NULL,
    balance_after NUMERIC(14,4) NOT NULL,
    unit_cost NUMERIC(14,4) NOT NULL DEFAULT 0.0000,
    reference_type VARCHAR(60),
    reference_id BIGINT,
    idempotency_key VARCHAR(160),
    notes VARCHAR(500),
    created_by VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_inv_movement_idempotency UNIQUE (company_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_inv_materials_company ON inv_materials(company_id);
CREATE INDEX IF NOT EXISTS idx_inv_locations_company ON inv_storage_locations(company_id);
CREATE INDEX IF NOT EXISTS idx_inv_batches_fifo ON inv_stock_batches(company_id, material_id, location_id, expiry_date, received_at);
CREATE INDEX IF NOT EXISTS idx_inv_movements_company_mat ON inv_stock_movements(company_id, material_id, created_at DESC);
