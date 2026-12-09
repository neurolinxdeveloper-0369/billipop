-- Cleanly remove all demo inventory overlays and unapproved auto-generated demo recipe drafts
-- while preserving all real raw materials, menu dishes, categories, POS orders, and approved recipes.

UPDATE inv_materials
SET demo_mode_enabled = FALSE,
    demo_stock_qty = NULL,
    demo_reorder_level = NULL,
    demo_target_stock = NULL,
    demo_unit_price = NULL,
    demo_notes = NULL
WHERE demo_mode_enabled = TRUE
   OR demo_stock_qty IS NOT NULL
   OR demo_reorder_level IS NOT NULL
   OR demo_target_stock IS NOT NULL
   OR demo_unit_price IS NOT NULL
   OR demo_notes IS NOT NULL;

DELETE FROM inv_recipe_versions
WHERE recipe_id IN (
    SELECT id FROM inv_recipes
    WHERE is_demo_estimate = TRUE
      AND recipe_status = 'ESTIMATED_NEEDS_CONFIRMATION'
      AND approved_by IS NULL
      AND reviewed_by IS NULL
      AND id NOT IN (SELECT recipe_id FROM inv_production_batches WHERE recipe_id IS NOT NULL)
);

DELETE FROM inv_recipe_items
WHERE recipe_id IN (
    SELECT id FROM inv_recipes
    WHERE is_demo_estimate = TRUE
      AND recipe_status = 'ESTIMATED_NEEDS_CONFIRMATION'
      AND approved_by IS NULL
      AND reviewed_by IS NULL
      AND id NOT IN (SELECT recipe_id FROM inv_production_batches WHERE recipe_id IS NOT NULL)
);

DELETE FROM inv_recipes
WHERE is_demo_estimate = TRUE
  AND recipe_status = 'ESTIMATED_NEEDS_CONFIRMATION'
  AND approved_by IS NULL
  AND reviewed_by IS NULL
  AND id NOT IN (SELECT recipe_id FROM inv_production_batches WHERE recipe_id IS NOT NULL);
