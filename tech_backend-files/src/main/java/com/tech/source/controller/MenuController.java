package com.tech.source.controller;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/menus")
public class MenuController {

    @Autowired private UserRepository userRepository;
    @Autowired private RolePrivilegeRepository rolePrivilegeRepository;
    @Autowired private MenuItemRepository menuItemRepository;

    private static final Set<String> INVENTORY_ROUTES = Set.of(
            "/res-inventory",
            "/res-raw-materials",
            "/res-storage-management",
            "/res-recipes",
            "/res-vendors",
            "/res-waste",
            "/res-inventory-reports"
    );

    private static final Set<String> INVENTORY_NAMES = Set.of(
            "inventory",
            "menu management",
            "raw materials",
            "storage management",
            "recipes & production",
            "vendors & procurement",
            "waste management",
            "inventory reports"
    );

    @GetMapping("/debug-privileges/{email}")
    public ResponseEntity<?> debugPrivileges(@PathVariable String email) {
        var userOpt = userRepository.findByEmail(email);
        if (userOpt.isEmpty()) return ResponseEntity.ok("User not found");

        User user = userOpt.get();
        Role role = user.getRole();
        if (role == null) return ResponseEntity.ok("No role for user");

        var privs = rolePrivilegeRepository.findByRole(role).stream().map(p -> {
            Map<String, Object> map = new HashMap<>();
            map.put("menuName", p.getMenuItem().getName());
            map.put("menuId", p.getMenuItem().getId());
            map.put("parentId", p.getMenuItem().getParentId());
            map.put("canRead", p.getCanRead());
            return map;
        }).collect(Collectors.toList());

        return ResponseEntity.ok(privs);
    }

    // Fetch menus by username / email with safe, company-scoped repair for eligible roles
    @Transactional
    @GetMapping("/my-menus/{email}")
    public ResponseEntity<?> getMyMenus(@PathVariable String email) {
        var userOpt = userRepository.findByEmail(email);

        if (userOpt.isEmpty()) {
            return ResponseEntity.status(404).body("User not found");
        }

        User user = userOpt.get();
        Role role = user.getRole();

        if (role == null) {
            return ResponseEntity.ok(List.of());
        }

        List<RolePrivilege> privileges = new ArrayList<>(rolePrivilegeRepository.findByRole(role));

        String roleName = role.getName() != null ? role.getName().trim().toLowerCase(Locale.ROOT) : "";
        boolean hasCompanyScope = role.getCompany() != null || user.getCompany() != null;
        boolean isMasterAdmin = "master admin".equals(roleName) || !hasCompanyScope;
        boolean isCompanyAdminRole = !isMasterAdmin && roleName.contains("admin");
        boolean hasMenuManagementRead = !isMasterAdmin && privileges.stream()
                .anyMatch(p -> p.getMenuItem() != null
                        && Boolean.TRUE.equals(p.getCanRead())
                        && ("/res-inventory".equalsIgnoreCase(p.getMenuItem().getFrontendRoute())
                            || "Menu Management".equalsIgnoreCase(p.getMenuItem().getName())
                            || "Inventory".equalsIgnoreCase(p.getMenuItem().getName())));

        if (!isMasterAdmin && (isCompanyAdminRole || hasMenuManagementRead) && menuItemRepository != null) {
            Map<Long, List<RolePrivilege>> privsByMenuId = privileges.stream()
                    .filter(p -> p.getMenuItem() != null && p.getMenuItem().getId() != null)
                    .collect(Collectors.groupingBy(p -> p.getMenuItem().getId()));

            for (MenuItem masterItem : menuItemRepository.findAll()) {
                if (masterItem == null || !Boolean.TRUE.equals(masterItem.getIsMasterEnabled())) {
                    continue;
                }
                if (!isInventorySuiteItem(masterItem)) {
                    continue;
                }

                List<RolePrivilege> existing = privsByMenuId.getOrDefault(masterItem.getId(), List.of());
                if (existing.isEmpty()) {
                    RolePrivilege rp = new RolePrivilege(role, masterItem, true, true, true);
                    try {
                        rp = rolePrivilegeRepository.save(rp);
                    } catch (Exception ignored) {}
                    privileges.add(rp);
                    privsByMenuId.put(masterItem.getId(), List.of(rp));
                } else if (existing.stream().noneMatch(p -> Boolean.TRUE.equals(p.getCanRead()))) {
                    RolePrivilege toEnable = existing.get(0);
                    toEnable.setCanRead(true);
                    toEnable.setCanWrite(true);
                    toEnable.setCanDelete(true);
                    try {
                        rolePrivilegeRepository.save(toEnable);
                    } catch (Exception ignored) {}
                }
            }
        }

        // Deduplicate by menuItem.id and resolve Inventory parent ID if present
        Map<Long, MenuItem> uniqueMenus = new LinkedHashMap<>();
        Long inventoryParentId = null;
        for (RolePrivilege p : privileges) {
            MenuItem mi = p.getMenuItem();
            if (mi == null || !Boolean.TRUE.equals(mi.getIsMasterEnabled()) || !Boolean.TRUE.equals(p.getCanRead())) {
                continue;
            }
            uniqueMenus.putIfAbsent(mi.getId(), mi);
            if ("Inventory".equalsIgnoreCase(mi.getName()) || "#".equals(mi.getFrontendRoute())) {
                inventoryParentId = mi.getId();
            }
        }

        final Long resolvedInvParentId = inventoryParentId;
        List<Map<String, Object>> menus = uniqueMenus.values().stream()
                .map(mi -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", mi.getId());
                    map.put("name", mi.getName() != null ? mi.getName() : "");
                    map.put("route", mi.getFrontendRoute() != null ? mi.getFrontendRoute() : "");
                    map.put("icon", mi.getIcon() != null ? mi.getIcon() : "");
                    Long parentId = mi.getParentId() != null ? mi.getParentId() : 0L;
                    if (resolvedInvParentId != null
                            && !mi.getId().equals(resolvedInvParentId)
                            && isInventorySubmodule(mi)) {
                        parentId = resolvedInvParentId;
                    }
                    map.put("parentId", parentId);
                    return map;
                })
                .collect(Collectors.toList());

        menus.sort((a, b) -> Integer.compare(
                getMenuOrder((String) a.get("name"), (String) a.get("route")),
                getMenuOrder((String) b.get("name"), (String) b.get("route"))
        ));

        return ResponseEntity.ok(menus);
    }

    private static boolean isInventorySuiteItem(MenuItem item) {
        String name = item.getName() != null ? item.getName().trim().toLowerCase(Locale.ROOT) : "";
        String route = item.getFrontendRoute() != null ? item.getFrontendRoute().trim().toLowerCase(Locale.ROOT) : "";
        return INVENTORY_NAMES.contains(name) || INVENTORY_ROUTES.contains(route);
    }

    private static boolean isInventorySubmodule(MenuItem item) {
        String name = item.getName() != null ? item.getName().trim().toLowerCase(Locale.ROOT) : "";
        String route = item.getFrontendRoute() != null ? item.getFrontendRoute().trim().toLowerCase(Locale.ROOT) : "";
        if ("inventory".equals(name) || "#".equals(route)) {
            return false;
        }
        return INVENTORY_NAMES.contains(name) || INVENTORY_ROUTES.contains(route);
    }

    private static int getMenuOrder(String name, String route) {
        String n = (name != null ? name : "").toLowerCase().trim();
        String r = (route != null ? route : "").toLowerCase().trim();
        if (n.equals("dashboard") || r.equals("/res-dashboard")) return 10;
        if (n.equals("orders") || r.equals("/res-orders")) return 20;
        if (n.contains("kitchen") || n.contains("kds") || r.equals("/res-kitchen")) return 30;
        if (n.equals("inventory") || r.equals("#")) return 40;
        if (n.equals("menu management") || r.equals("/res-inventory")) return 41;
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
}
