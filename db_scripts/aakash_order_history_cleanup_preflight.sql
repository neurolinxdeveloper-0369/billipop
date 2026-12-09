-- =============================================================================
-- Billipop POS - Safe Preflight Check for "Aakash Food Spicy" Order Cleanup
-- Target DB: billipop_db (READ-ONLY - makes NO changes)
-- =============================================================================

\set ON_ERROR_STOP on

DO $$
DECLARE
    v_db_name text := current_database();
    v_match_count integer;
    v_company_id bigint;
    v_company_name text;
    v_orders_count bigint;
    v_items_count bigint;
    v_payments_count bigint;
    v_other_orders_count bigint;
    v_ext_fk_count integer;
BEGIN
    -- 1. Verify connected database
    IF v_db_name <> 'billipop_db' THEN
        RAISE EXCEPTION 'ABORT: Connected to "%", expected "billipop_db".', v_db_name;
    END IF;

    -- 2. Resolve target company strictly
    SELECT COUNT(*)
    INTO v_match_count
    FROM companies
    WHERE LOWER(TRIM(name)) LIKE '%aakash%food%spicy%';

    IF v_match_count = 0 THEN
        RAISE EXCEPTION 'ABORT: No company matching "Aakash Food Spicy" found in companies.';
    ELSIF v_match_count > 1 THEN
        RAISE EXCEPTION 'ABORT: Multiple companies (%) match "Aakash Food Spicy". Refine selector.', v_match_count;
    END IF;

    SELECT id, name
    INTO v_company_id, v_company_name
    FROM companies
    WHERE LOWER(TRIM(name)) LIKE '%aakash%food%spicy%';

    -- 3. Verify no unexpected external FK references into customer_orders, order_items, payment_transactions
    SELECT COUNT(*)
    INTO v_ext_fk_count
    FROM pg_constraint c
    JOIN pg_class src ON src.oid = c.conrelid
    JOIN pg_namespace src_ns ON src_ns.oid = src.relnamespace
    JOIN pg_class tgt ON tgt.oid = c.confrelid
    JOIN pg_namespace tgt_ns ON tgt_ns.oid = tgt.relnamespace
    WHERE c.contype = 'f'
      AND tgt_ns.nspname = 'public'
      AND tgt.relname IN ('customer_orders', 'order_items', 'payment_transactions')
      AND NOT (src_ns.nspname = 'public' AND src.relname IN ('customer_orders', 'order_items', 'payment_transactions'));

    IF v_ext_fk_count > 0 THEN
        RAISE EXCEPTION 'ABORT: Found % unexpected foreign-key reference(s) into order/payment tables.', v_ext_fk_count;
    END IF;

    -- 4. Count affected records for target company vs other companies
    SELECT COUNT(*) INTO v_orders_count
    FROM customer_orders WHERE company_id = v_company_id;

    SELECT COUNT(*) INTO v_items_count
    FROM order_items WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = v_company_id);

    SELECT COUNT(*) INTO v_payments_count
    FROM payment_transactions WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = v_company_id);

    SELECT COUNT(*) INTO v_other_orders_count
    FROM customer_orders WHERE company_id <> v_company_id;

    RAISE NOTICE '=== DRY-RUN PREFLIGHT REPORT ===';
    RAISE NOTICE 'Database              : %', v_db_name;
    RAISE NOTICE 'Target Company        : % (id=%)', v_company_name, v_company_id;
    RAISE NOTICE 'customer_orders       : % rows to delete', v_orders_count;
    RAISE NOTICE 'order_items           : % rows to delete', v_items_count;
    RAISE NOTICE 'payment_transactions  : % rows to delete', v_payments_count;
    RAISE NOTICE 'Other companies orders: % rows (UNTOUCHED)', v_other_orders_count;
    RAISE NOTICE 'Preserved tables      : companies, branches, users, roles, role_privileges, subscription_plans, company_subscriptions, restaurant_settings, restaurant_printers, restaurant_tables, dishes, dish_categories, employees, employee_shifts, support_tickets';
END $$;
