package com.tech.source;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import com.tech.source.service.DishImageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Configuration
public class DataInitializer {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    @Autowired(required = false)
    private CompanyRepository companyRepository;

    @Autowired(required = false)
    private DishImageService dishImageService;

    @Value("${erp.dish-images.auto-sync-startup:true}")
    private boolean autoSyncDishImagesOnStartup = true;

    public static final List<String> INVENTORY_ROUTES = List.of(
            "/res-inventory",
            "/res-raw-materials",
            "/res-storage-management",
            "/res-recipes",
            "/res-vendors",
            "/res-waste",
            "/res-inventory-reports"
    );

    @Bean
    public CommandLineRunner initData(
            UserRepository userRepository,
            RoleRepository roleRepository,
            MenuItemRepository menuItemRepository,
            RolePrivilegeRepository rolePrivilegeRepository,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate) {

        return args -> {
            ensureInventoryAndImageSchemaRepairs(jdbcTemplate);

            try {
                // Remove duplicate menu items with identical names keeping the earliest ID
                jdbcTemplate.execute("DELETE FROM role_privileges WHERE menu_item_id IN (" +
                        "SELECT id FROM menu_items WHERE id NOT IN (" +
                        "SELECT MIN(id) FROM menu_items GROUP BY LOWER(TRIM(name))" +
                        "))");
                jdbcTemplate.execute("DELETE FROM menu_items WHERE id NOT IN (" +
                        "SELECT MIN(id) FROM menu_items GROUP BY LOWER(TRIM(name))" +
                        ")");

                // Remove duplicate menu items sharing the same non-container frontend_route
                jdbcTemplate.execute("DELETE FROM role_privileges WHERE menu_item_id IN (" +
                        "SELECT id FROM menu_items WHERE frontend_route IS NOT NULL AND frontend_route <> '#' " +
                        "AND id NOT IN (SELECT MIN(id) FROM menu_items WHERE frontend_route IS NOT NULL AND frontend_route <> '#' GROUP BY LOWER(TRIM(frontend_route)))" +
                        ")");
                jdbcTemplate.execute("DELETE FROM menu_items WHERE frontend_route IS NOT NULL AND frontend_route <> '#' " +
                        "AND id NOT IN (SELECT MIN(id) FROM menu_items WHERE frontend_route IS NOT NULL AND frontend_route <> '#' GROUP BY LOWER(TRIM(frontend_route)))");

                // Clean up obsolete /res-purchases route if present from earlier builds
                jdbcTemplate.execute("DELETE FROM role_privileges WHERE menu_item_id IN (" +
                        "SELECT id FROM menu_items WHERE frontend_route = '/res-purchases')");
                jdbcTemplate.execute("DELETE FROM menu_items WHERE frontend_route = '/res-purchases'");

                jdbcTemplate.execute("UPDATE menu_items SET parent_id = NULL, frontend_route = '#', is_master_enabled = TRUE WHERE LOWER(TRIM(name)) = 'inventory'");
                jdbcTemplate.execute("UPDATE menu_items SET name = 'Reports (CSV)' WHERE name = 'Reports'");
                jdbcTemplate.execute("UPDATE menu_items SET is_master_enabled = TRUE, parent_id = (SELECT id FROM menu_items WHERE LOWER(TRIM(name)) = 'inventory' LIMIT 1) " +
                        "WHERE (frontend_route IN ('/res-inventory', '/res-raw-materials', '/res-storage-management', '/res-recipes', '/res-vendors', '/res-waste', '/res-inventory-reports') " +
                        "OR LOWER(TRIM(name)) = 'menu management') AND LOWER(TRIM(name)) != 'inventory'");
            } catch (Exception e) {
                log.warn("Notice updating menu_items: {}", e.getMessage());
            }

            // 1. Seed Master Admin Role
            Role masterAdmin = roleRepository.findByNameAndCompanyIsNull("Master Admin").orElseGet(() ->
                    roleRepository.save(new Role("Master Admin", null))
            );

            // 2. Seed Default Admin User
            if (userRepository.findByEmail("ceo@rollintechno.in").isEmpty()) {
                User admin = new User("ceo@rollintechno.in", passwordEncoder.encode("CEO@rollintechno.in"));
                admin.setRole(masterAdmin);
                admin.setCompany(null);
                userRepository.save(admin);
            }

            // 3. Seed Standard Core Restaurant Menu Items in exact display order
            MenuItem dash = getOrCreateMenu(menuItemRepository, "Dashboard", "/res-dashboard", "layout-dashboard", "Restaurant", null);
            MenuItem orders = getOrCreateMenu(menuItemRepository, "Orders", "/res-orders", "clipboard-list", "Restaurant", null);
            MenuItem kitchen = getOrCreateMenu(menuItemRepository, "Kitchen KDS", "/res-kitchen", "monitor-play", "Restaurant", null);
            MenuItem inv = getOrCreateMenu(menuItemRepository, "Inventory", "#", "boxes", "Restaurant", null);
            MenuItem menuMgmt = getOrCreateMenu(menuItemRepository, "Menu Management", "/res-inventory", "book-open", "Restaurant", inv.getId());
            MenuItem rawMaterials = getOrCreateMenu(menuItemRepository, "Raw Materials", "/res-raw-materials", "package", "Restaurant", inv.getId());
            MenuItem storageMgmt = getOrCreateMenu(menuItemRepository, "Storage Management", "/res-storage-management", "warehouse", "Restaurant", inv.getId());
            MenuItem recipesProd = getOrCreateMenu(menuItemRepository, "Recipes & Production", "/res-recipes", "chef-hat", "Restaurant", inv.getId());
            MenuItem vendorsProc = getOrCreateMenu(menuItemRepository, "Vendors & Procurement", "/res-vendors", "truck", "Restaurant", inv.getId());
            MenuItem wasteMgmt = getOrCreateMenu(menuItemRepository, "Waste Management", "/res-waste", "trash-2", "Restaurant", inv.getId());
            MenuItem invReports = getOrCreateMenu(menuItemRepository, "Inventory Reports", "/res-inventory-reports", "bar-chart-2", "Restaurant", inv.getId());

            MenuItem billing = getOrCreateMenu(menuItemRepository, "Billing", "/res-billing", "receipt", "Restaurant", null);
            MenuItem analytics = getOrCreateMenu(menuItemRepository, "Analytics", "/res-analytics", "bar-chart-3", "Restaurant", null);
            MenuItem reports = getOrCreateMenu(menuItemRepository, "Reports (CSV)", "/res-reports", "file-text", "Restaurant", null);
            MenuItem documents = getOrCreateMenu(menuItemRepository, "Documents", "/res-documents", "file-text", "Restaurant", null);
            MenuItem staff = getOrCreateMenu(menuItemRepository, "Staff", "/res-staff", "users", "Restaurant", null);
            MenuItem support = getOrCreateMenu(menuItemRepository, "Support", "/res-support", "life-buoy", "Restaurant", null);
            MenuItem printerCanvas = getOrCreateMenu(menuItemRepository, "Printer Canvas", "/res-printers", "printer", "Restaurant", null);
            MenuItem branches = getOrCreateMenu(menuItemRepository, "Branches", "/res-branches", "store", "Restaurant", null);
            MenuItem settings = getOrCreateMenu(menuItemRepository, "Settings", "/res-settings", "settings", "Restaurant", null);
            MenuItem qrOrdering = getOrCreateMenu(menuItemRepository, "QR Ordering", "/res-qrordering", "qr-code", "Restaurant", null);

            List<MenuItem> inventorySuiteMenus = List.of(
                    inv, menuMgmt, rawMaterials, storageMgmt, recipesProd, vendorsProc, wasteMgmt, invReports
            );
            List<MenuItem> allMenus = List.of(
                    dash, orders, kitchen, inv, menuMgmt,
                    rawMaterials, storageMgmt, recipesProd, vendorsProc, wasteMgmt, invReports,
                    billing, analytics, reports, documents, staff, support, printerCanvas,
                    branches, settings, qrOrdering
            );

            // 4. Sync all 7 Inventory modules + parent for eligible company roles
            SyncStats stats = syncCompanyInventoryPrivileges(
                    roleRepository.findAll(),
                    rolePrivilegeRepository,
                    allMenus,
                    inventorySuiteMenus,
                    menuMgmt
            );

            long inventoryRecordsFound = menuItemRepository.findAll().stream()
                    .filter(m -> "Inventory".equalsIgnoreCase(m.getName())
                            || (m.getFrontendRoute() != null && INVENTORY_ROUTES.contains(m.getFrontendRoute())))
                    .count();

            log.info(
                    "Inventory menu sync complete: inventoryRecordsFound={}, eligibleCompanyRoles={}, permissionsRepaired={}, routes={}",
                    inventoryRecordsFound,
                    stats.eligibleRoles(),
                    stats.repairedPermissions(),
                    INVENTORY_ROUTES
            );

            if (autoSyncDishImagesOnStartup && companyRepository != null && dishImageService != null) {
                CompletableFuture.runAsync(() -> {
                    try {
                        for (Company c : companyRepository.findAll()) {
                            try {
                                dishImageService.syncVerifiedCatalogImages(c, "system-startup", false);
                            } catch (Exception ex) {
                                log.warn("Startup curated dish image sync notice for company {}: {}", c.getName(), ex.getMessage());
                            }
                        }
                    } catch (Exception ex) {
                        log.warn("Startup dish image sync skipped: {}", ex.getMessage());
                    }
                });
            }
        };
    }

    static void ensureInventoryAndImageSchemaRepairs(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) return;
        List<String> statements = List.of(
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS barcode VARCHAR(100)",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_url VARCHAR(1000)",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_source VARCHAR(50) DEFAULT 'NONE'",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_verification_status VARCHAR(50) DEFAULT 'UNVERIFIED'",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_attribution VARCHAR(500)",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_checksum VARCHAR(64)",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_updated_at TIMESTAMP",
                "ALTER TABLE dishes ADD COLUMN IF NOT EXISTS image_version INTEGER DEFAULT 1",
                "ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS recipe_status VARCHAR(40) DEFAULT 'APPROVED_OPERATIONAL'",
                "ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS is_demo_estimate BOOLEAN DEFAULT FALSE",
                "ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS reviewed_by VARCHAR(160)",
                "ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP",
                "ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS approved_by VARCHAR(160)",
                "ALTER TABLE inv_recipes ADD COLUMN IF NOT EXISTS approved_at TIMESTAMP",
                "UPDATE inv_recipes SET recipe_status = 'APPROVED_OPERATIONAL' WHERE recipe_status IS NULL",
                "UPDATE inv_recipes SET is_demo_estimate = FALSE WHERE is_demo_estimate IS NULL",
                "ALTER TABLE inv_recipe_items ALTER COLUMN material_id DROP NOT NULL",
                "ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS ingredient_name VARCHAR(160)",
                "ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS estimated_unit_price NUMERIC(14, 4)",
                "ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS price_source VARCHAR(40) DEFAULT 'ACTUAL_COST'",
                "ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS mapping_status VARCHAR(40) DEFAULT 'MAPPED'",
                "ALTER TABLE inv_recipe_items ADD COLUMN IF NOT EXISTS mapping_note VARCHAR(300)",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS ingredient_aliases VARCHAR(1000)",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_mode_enabled BOOLEAN DEFAULT FALSE",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_stock_qty NUMERIC(14, 4)",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_reorder_level NUMERIC(14, 4)",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_target_stock NUMERIC(14, 4)",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_unit_price NUMERIC(14, 4)",
                "ALTER TABLE inv_materials ADD COLUMN IF NOT EXISTS demo_notes VARCHAR(300)",
                "UPDATE inv_materials SET demo_mode_enabled = FALSE, demo_stock_qty = NULL, demo_reorder_level = NULL, demo_target_stock = NULL, demo_unit_price = NULL, demo_notes = NULL WHERE demo_mode_enabled IS NULL OR demo_mode_enabled = TRUE OR demo_stock_qty IS NOT NULL OR demo_reorder_level IS NOT NULL OR demo_target_stock IS NOT NULL OR demo_unit_price IS NOT NULL OR demo_notes IS NOT NULL",
                "DELETE FROM inv_recipe_versions WHERE recipe_id IN (SELECT id FROM inv_recipes WHERE is_demo_estimate = TRUE AND recipe_status = 'ESTIMATED_NEEDS_CONFIRMATION' AND approved_by IS NULL AND reviewed_by IS NULL AND id NOT IN (SELECT recipe_id FROM inv_production_batches WHERE recipe_id IS NOT NULL))",
                "DELETE FROM inv_recipe_items WHERE recipe_id IN (SELECT id FROM inv_recipes WHERE is_demo_estimate = TRUE AND recipe_status = 'ESTIMATED_NEEDS_CONFIRMATION' AND approved_by IS NULL AND reviewed_by IS NULL AND id NOT IN (SELECT recipe_id FROM inv_production_batches WHERE recipe_id IS NOT NULL))",
                "DELETE FROM inv_recipes WHERE is_demo_estimate = TRUE AND recipe_status = 'ESTIMATED_NEEDS_CONFIRMATION' AND approved_by IS NULL AND reviewed_by IS NULL AND id NOT IN (SELECT recipe_id FROM inv_production_batches WHERE recipe_id IS NOT NULL)",
                "ALTER TABLE inv_purchase_orders ADD COLUMN IF NOT EXISTS calculation_summary VARCHAR(1000)",
                "ALTER TABLE inv_goods_receipt_items ADD COLUMN IF NOT EXISTS accepted_qty NUMERIC(14, 4)",
                "ALTER TABLE inv_goods_receipt_items ADD COLUMN IF NOT EXISTS rejected_qty NUMERIC(14, 4) DEFAULT 0",
                "ALTER TABLE inv_goods_receipt_items ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(300)",
                "UPDATE inv_recipe_items SET price_source = 'ACTUAL_COST' WHERE price_source IS NULL",
                "UPDATE inv_recipe_items SET mapping_status = CASE WHEN material_id IS NOT NULL THEN 'MAPPED' ELSE 'NEEDS_MAPPING' END WHERE mapping_status IS NULL",
                // Convert Hibernate @Lob OID columns back to BYTEA if created on live Postgres before this fix
                "DO $$ BEGIN " +
                        "IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='dish_image_assets' AND column_name='image_bytes' AND data_type='oid') THEN " +
                        "ALTER TABLE dish_image_assets DROP COLUMN image_bytes; " +
                        "ALTER TABLE dish_image_assets ADD COLUMN image_bytes BYTEA; " +
                        "END IF; " +
                        "IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='dish_image_history' AND column_name='image_bytes' AND data_type='oid') THEN " +
                        "ALTER TABLE dish_image_history DROP COLUMN image_bytes; " +
                        "ALTER TABLE dish_image_history ADD COLUMN image_bytes BYTEA; " +
                        "END IF; " +
                        "END $$",
                // Recover dishes wrongly marked MISSING/BROKEN_URL due to the prior OID bug when no manual removal occurred
                "UPDATE dishes d SET image_verification_status = 'UNVERIFIED' " +
                        "WHERE d.image_url IS NULL AND d.image_verification_status IN ('MISSING', 'BROKEN_URL') " +
                        "AND NOT EXISTS (SELECT 1 FROM dish_image_history h WHERE h.dish_id = d.id) " +
                        "AND NOT EXISTS (SELECT 1 FROM dish_image_assets a WHERE a.dish_id = d.id)"
        );
        for (String sql : statements) {
            try {
                jdbcTemplate.execute(sql);
            } catch (Exception ex) {
                log.warn("Schema repair notice for statement [{}]: {}", sql, ex.getMessage());
            }
        }
    }

    public record SyncStats(int eligibleRoles, int repairedPermissions) {}

    static SyncStats syncCompanyInventoryPrivileges(
            List<Role> roles,
            RolePrivilegeRepository rolePrivilegeRepository,
            List<MenuItem> allMenus,
            List<MenuItem> inventorySuiteMenus,
            MenuItem menuMgmt) {
        int eligibleRoles = 0;
        int repairedPermissions = 0;

        for (Role role : roles) {
            if (role.getCompany() == null) {
                continue;
            }
            String roleName = role.getName() != null ? role.getName().trim().toLowerCase(Locale.ROOT) : "";
            if ("master admin".equals(roleName)) {
                continue;
            }

            boolean isCompanyAdminRole = roleName.contains("admin");
            List<RolePrivilege> existingPrivs = rolePrivilegeRepository.findByRole(role);
            if (existingPrivs == null) {
                existingPrivs = List.of();
            }

            if (existingPrivs.isEmpty()) {
                if (isCompanyAdminRole) {
                    eligibleRoles++;
                    for (MenuItem m : allMenus) {
                        try {
                            rolePrivilegeRepository.save(new RolePrivilege(role, m, true, true, true));
                            repairedPermissions++;
                        } catch (Exception ignored) {}
                    }
                }
                continue;
            }

            boolean hasMenuManagementRead = existingPrivs.stream()
                    .anyMatch(p -> p.getMenuItem() != null
                            && Boolean.TRUE.equals(p.getCanRead())
                            && (menuMgmt.getId().equals(p.getMenuItem().getId())
                                || "/res-inventory".equalsIgnoreCase(p.getMenuItem().getFrontendRoute())
                                || "Menu Management".equalsIgnoreCase(p.getMenuItem().getName())));

            if (!isCompanyAdminRole && !hasMenuManagementRead) {
                continue;
            }

            eligibleRoles++;
            Map<Long, List<RolePrivilege>> privsByMenuId = existingPrivs.stream()
                    .filter(p -> p.getMenuItem() != null && p.getMenuItem().getId() != null)
                    .collect(Collectors.groupingBy(p -> p.getMenuItem().getId()));

            for (MenuItem invMenu : inventorySuiteMenus) {
                if (invMenu.getId() == null) {
                    continue;
                }
                List<RolePrivilege> matching = privsByMenuId.getOrDefault(invMenu.getId(), List.of());
                if (matching.isEmpty()) {
                    try {
                        rolePrivilegeRepository.save(new RolePrivilege(role, invMenu, true, true, true));
                        repairedPermissions++;
                    } catch (Exception ignored) {}
                } else if (matching.stream().noneMatch(p -> Boolean.TRUE.equals(p.getCanRead()))) {
                    for (RolePrivilege existing : matching) {
                        try {
                            existing.setCanRead(true);
                            existing.setCanWrite(true);
                            existing.setCanDelete(true);
                            rolePrivilegeRepository.save(existing);
                            repairedPermissions++;
                        } catch (Exception ignored) {}
                    }
                }
            }
        }
        return new SyncStats(eligibleRoles, repairedPermissions);
    }

    static MenuItem getOrCreateMenu(
            MenuItemRepository repo,
            String name,
            String route,
            String icon,
            String industry,
            Long parentId) {
        List<MenuItem> all = repo.findAll();
        Optional<MenuItem> byRoute = (route != null && !"#".equals(route))
                ? all.stream().filter(m -> route.equalsIgnoreCase(m.getFrontendRoute() != null ? m.getFrontendRoute().trim() : "")).findFirst()
                : Optional.empty();

        Optional<MenuItem> match = byRoute.isPresent()
                ? byRoute
                : all.stream().filter(m -> m.getName() != null && name.equalsIgnoreCase(m.getName().trim())).findFirst();

        return match.map(existing -> {
            boolean changed = false;
            if (!name.equals(existing.getName())) {
                existing.setName(name);
                changed = true;
            }
            if (parentId == null) {
                if (existing.getParentId() != null) {
                    existing.setParentId(null);
                    changed = true;
                }
            } else if (!parentId.equals(existing.getParentId())) {
                existing.setParentId(parentId);
                changed = true;
            }
            if (route != null && !route.equals(existing.getFrontendRoute())) {
                existing.setFrontendRoute(route);
                changed = true;
            }
            if (icon != null && !icon.equals(existing.getIcon())) {
                existing.setIcon(icon);
                changed = true;
            }
            if (industry != null && !industry.equals(existing.getIndustryType())) {
                existing.setIndustryType(industry);
                changed = true;
            }
            if (!Boolean.TRUE.equals(existing.getIsMasterEnabled())) {
                existing.setIsMasterEnabled(true);
                changed = true;
            }
            return changed ? repo.save(existing) : existing;
        }).orElseGet(() -> {
            MenuItem item = new MenuItem(name, route, icon);
            item.setIndustryType(industry);
            item.setIsMasterEnabled(true);
            item.setParentId(parentId);
            return repo.save(item);
        });
    }
}
