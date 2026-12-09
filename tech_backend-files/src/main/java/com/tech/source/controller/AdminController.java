package com.tech.source.controller;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")

public class AdminController {

    @Autowired private JdbcTemplate jdbcTemplate;

    @Autowired private CompanyRepository companyRepository;
    @Autowired private MenuItemRepository menuItemRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private RolePrivilegeRepository rolePrivilegeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private BranchRepository branchRepository;
    @Autowired private DeviceSessionRepository deviceSessionRepository;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    // --- DEVICE SESSIONS ---

    @GetMapping("/pending-devices")
    public ResponseEntity<?> getPendingDevices() {
        return ResponseEntity.ok(deviceSessionRepository.findAll().stream().filter(s -> !s.getIsApproved()).collect(Collectors.toList()));
    }

    @PostMapping("/approve-device/{id}")
    public ResponseEntity<?> approveDevice(@PathVariable Long id) {
        var session = deviceSessionRepository.findById(id).orElseThrow();
        session.setIsApproved(true);
        deviceSessionRepository.save(session);
        return ResponseEntity.ok().build();
    }

    // --- MENU ITEMS (Global Modules) ---
    
    @GetMapping("/menu-items")
    public ResponseEntity<List<MenuItem>> getAllMenuItems() {
        List<MenuItem> items = new java.util.ArrayList<>(menuItemRepository.findAll());
        items.sort((a, b) -> Integer.compare(
            getMenuOrder(a.getName(), a.getFrontendRoute()),
            getMenuOrder(b.getName(), b.getFrontendRoute())
        ));
        return ResponseEntity.ok(items);
    }

    private static int getMenuOrder(String name, String route) {
        String n = (name != null ? name : "").toLowerCase().trim();
        String r = (route != null ? route : "").toLowerCase().trim();
        if (n.equals("dashboard") || r.equals("/res-dashboard")) return 10;
        if (n.equals("orders") || r.equals("/res-orders")) return 20;
        if (n.contains("kitchen") || n.contains("kds") || r.equals("/res-kitchen")) return 30;
        if (n.equals("menu management")) return 41;
        if (n.equals("inventory") || r.equals("/res-inventory") || r.equals("#")) return 40;
        if (n.equals("raw materials") || r.equals("/res-raw-materials")) return 42;
        if (n.equals("storage management") || r.equals("/res-storage-management")) return 43;
        if (n.equals("recipes & production") || r.equals("/res-recipes")) return 44;
        if (n.equals("vendors & procurement") || r.equals("/res-vendors")) return 45;
        if (n.equals("waste management") || r.equals("/res-waste")) return 46;
        if (n.equals("inventory reports") || r.equals("/res-inventory-reports")) return 47;
        if (n.equals("billing") || r.equals("/res-billing")) return 50;
        if (n.equals("analytics") || r.equals("/res-analytics")) return 60;
        if (n.contains("report") || r.equals("/res-reports")) return 70;
        if (n.equals("documents") || r.equals("/res-documents")) return 80;
        if (n.equals("staff") || r.equals("/res-staff")) return 90;
        if (n.equals("support") || r.equals("/res-support")) return 100;
        if (n.contains("printer") || r.equals("/res-printers")) return 110;
        if (n.equals("branches") || r.equals("/res-branches")) return 120;
        if (n.equals("settings") || r.equals("/res-settings")) return 130;
        if (n.contains("qr") || r.equals("/res-qrordering")) return 140;
        return 999;
    }

    @PostMapping("/menu-items")
    public ResponseEntity<MenuItem> createMenuItem(@RequestBody MenuItem menuItem) {
        if (menuItem.getIndustryType() == null) menuItem.setIndustryType("All");
        return ResponseEntity.ok(menuItemRepository.save(menuItem));
    }

    @PutMapping("/menu-items/{id}")
    public ResponseEntity<MenuItem> updateMenuItem(@PathVariable Long id, @RequestBody MenuItem updatedItem) {
        return menuItemRepository.findById(id).map(item -> {
            item.setName(updatedItem.getName());
            item.setFrontendRoute(updatedItem.getFrontendRoute());
            item.setIcon(updatedItem.getIcon());
            item.setIsMasterEnabled(updatedItem.getIsMasterEnabled());
            item.setIndustryType(updatedItem.getIndustryType() != null ? updatedItem.getIndustryType() : "All");
            item.setParentId(updatedItem.getParentId());
            return ResponseEntity.ok(menuItemRepository.save(item));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/menu-items/{id}")
    public ResponseEntity<?> deleteMenuItem(@PathVariable Long id) {
        menuItemRepository.deleteById(id);
        return ResponseEntity.ok().build();
    }

    // --- COMPANIES (Clients) ---

    @GetMapping("/companies")
    public ResponseEntity<?> getCompanies() {
        // Return lightweight list without the heavy logoBase64 field
        java.util.List<Company> list = companyRepository.findAll();
        var dtoList = list.stream().map(c -> {
            java.util.Map<String, Object> map = new java.util.HashMap<>();
            map.put("id", c.getId());
            map.put("name", c.getName());
            map.put("industryType", c.getIndustryType());
            map.put("isActive", c.getIsActive());
            map.put("contactNumber", c.getContactNumber());
            map.put("address", c.getAddress());
            map.put("clientName", c.getClientName());
            map.put("websiteUrl", c.getWebsiteUrl());
            map.put("totalTables", c.getTotalTables());
            map.put("totalFloors", c.getTotalFloors());
            map.put("bypassDeviceLimit", c.getBypassDeviceLimit());
            return map;
        }).collect(java.util.stream.Collectors.toList());
        return ResponseEntity.ok(dtoList);
    }

    @GetMapping("/companies/{id}")
    public ResponseEntity<Company> getCompany(@PathVariable Long id) {
        return companyRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/companies/{id}")
    public ResponseEntity<Company> updateCompany(@PathVariable Long id, @RequestBody Company updatedCompany) {
        return companyRepository.findById(id).map(company -> {
            company.setName(updatedCompany.getName());
            company.setIndustryType(updatedCompany.getIndustryType());
            company.setIsActive(updatedCompany.getIsActive());
            company.setLogoBase64(updatedCompany.getLogoBase64());
            company.setContactNumber(updatedCompany.getContactNumber());
            company.setAddress(updatedCompany.getAddress());
            company.setClientName(updatedCompany.getClientName());
            company.setWebsiteUrl(updatedCompany.getWebsiteUrl());
            company.setTotalTables(updatedCompany.getTotalTables());
            company.setTotalFloors(updatedCompany.getTotalFloors());
            company.setGstin(updatedCompany.getGstin());
            company.setPanNumber(updatedCompany.getPanNumber());
            company.setRegistrationNumber(updatedCompany.getRegistrationNumber());
            company.setFoodLicense(updatedCompany.getFoodLicense());
            company.setOperatingHours(updatedCompany.getOperatingHours());
            company.setServiceModel(updatedCompany.getServiceModel());
            company.setKitchenSetup(updatedCompany.getKitchenSetup());
            return ResponseEntity.ok(companyRepository.save(company));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/companies/{id}/bypass-limit")
    public ResponseEntity<Company> toggleBypassLimit(@PathVariable Long id, @RequestBody java.util.Map<String, Boolean> payload) {
        return companyRepository.findById(id).map(company -> {
            company.setBypassDeviceLimit(payload.get("bypass"));
            return ResponseEntity.ok(companyRepository.save(company));
        }).orElse(ResponseEntity.notFound().build());
    }

    @Transactional(rollbackFor = Exception.class)
    @DeleteMapping("/companies/{id}")
    public ResponseEntity<?> deleteCompany(@PathVariable Long id) {
        try {
            // 1. Employee Shifts & Employees
            jdbcTemplate.update("DELETE FROM employee_shifts WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM employees WHERE company_id = ?", id);

            // 2. Fresh Inventory Module Records (in FK-safe order)
            jdbcTemplate.update("DELETE FROM inv_audit_logs WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_vendor_invoice_items WHERE vendor_invoice_id IN (SELECT id FROM inv_vendor_invoices WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_vendor_invoices WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_whatsapp_logs WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_po_histories WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_production_variances WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_dish_stocks WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_recipe_versions WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_stock_movements WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_stock_audit_items WHERE audit_id IN (SELECT id FROM inv_stock_audits WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_stock_audits WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_waste_entries WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_production_batch_items WHERE production_batch_id IN (SELECT id FROM inv_production_batches WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_production_batches WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_vendor_payments WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_goods_receipt_items WHERE goods_receipt_id IN (SELECT id FROM inv_goods_receipts WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_goods_receipts WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_purchase_order_items WHERE purchase_order_id IN (SELECT id FROM inv_purchase_orders WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_purchase_orders WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_vendor_material_prices WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_recipe_items WHERE recipe_id IN (SELECT id FROM inv_recipes WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_recipes WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_stock_transfer_items WHERE transfer_id IN (SELECT id FROM inv_stock_transfers WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM inv_stock_transfers WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_stock_batches WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_location_stocks WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_materials WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_vendors WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_storage_locations WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM inv_material_categories WHERE company_id = ?", id);

            // 3. Payments & Orders
            jdbcTemplate.update("DELETE FROM payment_transactions WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM order_items WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM customer_orders WHERE company_id = ?", id);

            // 3. Restaurant Settings (Dishes, Categories, Tables, Settings, Printers)
            jdbcTemplate.update("DELETE FROM dishes WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM dish_categories WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM restaurant_tables WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM restaurant_settings WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM restaurant_printers WHERE company_id = ?", id);

            // 4. Auth & Users (Device Sessions, Users, Role Privileges, Roles)
            jdbcTemplate.update("DELETE FROM device_sessions WHERE email IN (SELECT email FROM users WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM users WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM role_privileges WHERE role_id IN (SELECT id FROM roles WHERE company_id = ?)", id);
            jdbcTemplate.update("DELETE FROM roles WHERE company_id = ?", id);

            // 5. Subscriptions, Support Tickets & Branches
            jdbcTemplate.update("DELETE FROM company_subscriptions WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM support_tickets WHERE company_id = ?", id);
            jdbcTemplate.update("DELETE FROM branches WHERE company_id = ?", id);

            companyRepository.deleteById(id);
            return ResponseEntity.ok().build();
        } catch (Exception e) {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            }
            return ResponseEntity.status(500).body(java.util.Map.of(
                    "message", e.getMessage() != null ? e.getMessage() : "Company deletion failed",
                    "error", e.toString()
            ));
        }
    }

    @PostMapping("/companies")
    public ResponseEntity<?> createCompany(@RequestBody CompanyProvisionDTO dto) {
        // 1. Create Company
        Company company = new Company(dto.getCompanyName(), dto.getIndustryType());
        company.setLogoBase64(dto.getLogoBase64());
        company.setContactNumber(dto.getContactNumber());
        company.setAddress(dto.getAddress());
        company.setClientName(dto.getClientName());
        company.setWebsiteUrl(dto.getWebsiteUrl());
        company.setTotalTables(dto.getTotalTables());
        company.setTotalFloors(dto.getTotalFloors());
        company.setGstin(dto.getGstin());
        company.setPanNumber(dto.getPanNumber());
        company.setRegistrationNumber(dto.getRegistrationNumber());
        company.setFoodLicense(dto.getFoodLicense());
        company.setOperatingHours(dto.getOperatingHours());
        company.setServiceModel(dto.getServiceModel());
        company.setKitchenSetup(dto.getKitchenSetup());
        company = companyRepository.save(company);

        // 2. Create Default "Company Admin" Role for this client
        Role clientAdminRole = new Role("Company Admin", company);
        clientAdminRole = roleRepository.save(clientAdminRole);

        // 3. Create the Admin User
        User adminUser = new User(dto.getEmail(), passwordEncoder.encode(dto.getPassword()));
        adminUser.setCompany(company);
        adminUser.setRole(clientAdminRole);
        userRepository.save(adminUser);

        // 4. Create Branches (if any)
        if (dto.getBranches() != null && !dto.getBranches().isEmpty()) {
            for (java.util.Map<String, String> b : dto.getBranches()) {
                Branch branch = new Branch();
                branch.setName(b.get("name"));
                branch.setLocation(b.get("location"));
                branch.setCompany(company);
                branchRepository.save(branch);
            }
        }

        // 5. Seed default active module privileges for this company's industry to Company Admin
        try {
            String industry = company.getIndustryType() != null ? company.getIndustryType() : "Restaurant";
            List<MenuItem> defaultMenus = menuItemRepository.findAll().stream()
                    .filter(MenuItem::getIsMasterEnabled)
                    .filter(m -> "All".equalsIgnoreCase(m.getIndustryType()) || industry.equalsIgnoreCase(m.getIndustryType()))
                    .toList();
            for (MenuItem mi : defaultMenus) {
                rolePrivilegeRepository.save(new RolePrivilege(clientAdminRole, mi, true, true, true));
            }
        } catch (Exception e) {
            System.err.println("Notice seeding initial company privileges: " + e.getMessage());
        }

        return ResponseEntity.ok(company);
    }

    // --- ROLES & PRIVILEGES (Client Provisioning) ---

    @GetMapping("/companies/{companyId}/roles")
    public ResponseEntity<List<Role>> getCompanyRoles(@PathVariable Long companyId) {
        return ResponseEntity.ok(roleRepository.findAll().stream()
                .filter(r -> r.getCompany() != null && r.getCompany().getId().equals(companyId))
                .collect(Collectors.toList()));
    }

    @PostMapping("/companies/{companyId}/roles")
    public ResponseEntity<?> createCompanyRole(@PathVariable Long companyId, @RequestBody Role role) {
        return companyRepository.findById(companyId).map(company -> {
            role.setCompany(company);
            return ResponseEntity.ok(roleRepository.save(role));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/roles")
    public ResponseEntity<Role> createRole(@RequestBody Role role) {
        return ResponseEntity.ok(roleRepository.save(role));
    }

    @PostMapping("/role-privileges")
    public ResponseEntity<RolePrivilege> assignPrivilege(@RequestBody RolePrivilege privilege) {
        return ResponseEntity.ok(rolePrivilegeRepository.save(privilege));
    }

    // --- COMPANY MODULE ASSIGNMENT ---

    @GetMapping("/companies/{companyId}/modules")
    public ResponseEntity<List<Long>> getCompanyModules(@PathVariable Long companyId) {
        List<Role> companyRoles = roleRepository.findAll().stream()
                .filter(r -> r.getCompany() != null && r.getCompany().getId().equals(companyId))
                .toList();
        
        if (companyRoles.isEmpty()) return ResponseEntity.notFound().build();

        Role adminRole = companyRoles.stream()
                .filter(r -> "Company Admin".equalsIgnoreCase(r.getName()) || (r.getName() != null && r.getName().toLowerCase().contains("admin")))
                .findFirst()
                .orElse(companyRoles.get(0));

        List<Long> assignedModuleIds = rolePrivilegeRepository.findByRole(adminRole).stream()
                .map(p -> p.getMenuItem().getId())
                .toList();
                
        return ResponseEntity.ok(assignedModuleIds);
    }

    @PostMapping("/companies/{companyId}/modules")
    public ResponseEntity<?> updateCompanyModules(@PathVariable Long companyId, @RequestBody List<Long> moduleIds) {
        List<Role> companyRoles = roleRepository.findAll().stream()
                .filter(r -> r.getCompany() != null && r.getCompany().getId().equals(companyId))
                .toList();

        if (companyRoles.isEmpty()) {
            Company comp = companyRepository.findById(companyId).orElse(null);
            if (comp == null) return ResponseEntity.notFound().build();
            Role newAdminRole = roleRepository.save(new Role("Company Admin", comp));
            companyRoles = List.of(newAdminRole);
        }

        Role adminRole = companyRoles.stream()
                .filter(r -> "Company Admin".equalsIgnoreCase(r.getName()) || (r.getName() != null && r.getName().toLowerCase().contains("admin")))
                .findFirst()
                .orElse(companyRoles.get(0));

        // Remove old privileges for adminRole
        List<RolePrivilege> existing = rolePrivilegeRepository.findByRole(adminRole);
        rolePrivilegeRepository.deleteAll(existing);

        // Add new privileges for adminRole
        if (moduleIds != null && !moduleIds.isEmpty()) {
            for (Long moduleId : moduleIds) {
                menuItemRepository.findById(moduleId).ifPresent(menuItem -> {
                    RolePrivilege rp = new RolePrivilege(adminRole, menuItem, true, true, true);
                    rolePrivilegeRepository.save(rp);
                });
            }
        }

        // Clean up removed modules across all other roles belonging to this company
        for (Role r : companyRoles) {
            if (!r.getId().equals(adminRole.getId())) {
                List<RolePrivilege> otherPrivs = rolePrivilegeRepository.findByRole(r);
                List<RolePrivilege> toRemove = otherPrivs.stream()
                        .filter(p -> p.getMenuItem() == null || (moduleIds != null && !moduleIds.contains(p.getMenuItem().getId())))
                        .toList();
                if (!toRemove.isEmpty()) {
                    rolePrivilegeRepository.deleteAll(toRemove);
                }
            }
        }
        
        return ResponseEntity.ok().build();
    }
}
