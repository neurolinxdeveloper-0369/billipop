-- =============================================================================
-- Billipop POS - Company-Scoped Order History Cleanup for "Aakash Food Spicy"
-- Target DB: billipop_db
--
-- MANDATORY BEFORE RUNNING:
-- 1. Take a full pg_dump backup first:
--    docker exec -t billipop_postgres pg_dump -U billipop -Fc billipop_db > billipop_pre_cleanup_$(date +%F_%H%M).dump
-- 2. Run aakash_order_history_cleanup_preflight.sql and review affected counts.
-- 3. This script ends with ROLLBACK; by default for a safe dry run.
--    Change ROLLBACK; to COMMIT; ONLY after approving the dry-run output.
-- =============================================================================

\set ON_ERROR_STOP on

BEGIN;

DO $$
DECLARE
    v_db_name text := current_database();
    v_match_count integer;
    v_company_id bigint;
    v_company_name text;
    v_del_payments bigint;
    v_del_items bigint;
    v_del_orders bigint;
    v_rem_orders bigint;
BEGIN
    IF v_db_name <> 'billipop_db' THEN
        RAISE EXCEPTION 'ABORT: Connected to "%", expected "billipop_db".', v_db_name;
    END IF;

    SELECT COUNT(*)
    INTO v_match_count
    FROM companies
    WHERE LOWER(TRIM(name)) LIKE '%aakash%food%spicy%';

    IF v_match_count <> 1 THEN
        RAISE EXCEPTION 'ABORT: Expected exactly 1 company matching "Aakash Food Spicy", found %.', v_match_count;
    END IF;

    SELECT id, name
    INTO v_company_id, v_company_name
    FROM companies
    WHERE LOWER(TRIM(name)) LIKE '%aakash%food%spicy%';

    -- 1. Delete payment transactions linked to target company's orders
    DELETE FROM payment_transactions
    WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = v_company_id);
    GET DIAGNOSTICS v_del_payments = ROW_COUNT;

    -- 2. Delete order items linked to target company's orders
    DELETE FROM order_items
    WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = v_company_id);
    GET DIAGNOSTICS v_del_items = ROW_COUNT;

    -- 3. Delete customer orders for target company
    DELETE FROM customer_orders
    WHERE company_id = v_company_id;
    GET DIAGNOSTICS v_del_orders = ROW_COUNT;

    -- 4. Reset table occupancy status to Free (preserving table configuration)
    UPDATE restaurant_tables
    SET status = 'Free'
    WHERE company_id = v_company_id
      AND status <> 'Free';

    SELECT COUNT(*) INTO v_rem_orders
    FROM customer_orders WHERE company_id = v_company_id;

    RAISE NOTICE 'Company: % (id=%)', v_company_name, v_company_id;
    RAISE NOTICE 'Deleted payment_transactions: %', v_del_payments;
    RAISE NOTICE 'Deleted order_items         : %', v_del_items;
    RAISE NOTICE 'Deleted customer_orders     : %', v_del_orders;
    RAISE NOTICE 'Remaining company orders    : %', v_rem_orders;
END $$;

-- DRY-RUN SAFETY DEFAULT:
-- Review the NOTICE output above. Replace ROLLBACK; with COMMIT; only after approval.
ROLLBACK;
