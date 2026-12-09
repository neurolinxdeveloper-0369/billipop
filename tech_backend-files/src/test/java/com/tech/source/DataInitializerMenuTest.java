package com.tech.source;

import com.tech.source.controller.MenuController;
import com.tech.source.model.Company;
import com.tech.source.model.MenuItem;
import com.tech.source.model.Role;
import com.tech.source.model.RolePrivilege;
import com.tech.source.model.User;
import com.tech.source.repository.MenuItemRepository;
import com.tech.source.repository.RolePrivilegeRepository;
import com.tech.source.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataInitializerMenuTest {

    @Mock private RolePrivilegeRepository rolePrivilegeRepository;
    @Mock private UserRepository userRepository;
    @Mock private MenuItemRepository menuItemRepository;
    @InjectMocks private MenuController menuController;

    private static MenuItem menu(long id, String name, String route, Long parentId) {
        MenuItem m = new MenuItem(name, route, "boxes");
        m.setId(id);
        m.setParentId(parentId);
        m.setIndustryType("Restaurant");
        m.setIsMasterEnabled(true);
        return m;
    }

    @Test
    void syncCompanyInventoryPrivilegesIsIdempotentAndCompanyScoped() {
        Company company = new Company("Aakash Food Spicy", "Restaurant");
        company.setId(1L);

        MenuItem inv = menu(4L, "Inventory", "#", null);
        MenuItem menuMgmt = menu(5L, "Menu Management", "/res-inventory", 4L);
        MenuItem raw = menu(6L, "Raw Materials", "/res-raw-materials", 4L);
        MenuItem storage = menu(7L, "Storage Management", "/res-storage-management", 4L);
        MenuItem recipes = menu(8L, "Recipes & Production", "/res-recipes", 4L);
        MenuItem vendors = menu(9L, "Vendors & Procurement", "/res-vendors", 4L);
        MenuItem waste = menu(10L, "Waste Management", "/res-waste", 4L);
        MenuItem reports = menu(11L, "Inventory Reports", "/res-inventory-reports", 4L);
        List<MenuItem> newInvMenus = List.of(raw, storage, recipes, vendors, waste, reports);
        List<MenuItem> allMenus = List.of(inv, menuMgmt, raw, storage, recipes, vendors, waste, reports);

        Role masterAdmin = new Role("Master Admin", null);
        Role companyAdmin = new Role("Company Admin", company);
        Role cashier = new Role("Cashier", company);

        RolePrivilege existingInvPriv = new RolePrivilege(companyAdmin, inv, true, true, true);
        RolePrivilege existingMenuMgmtPriv = new RolePrivilege(companyAdmin, menuMgmt, true, true, true);
        RolePrivilege disabledRawPriv = new RolePrivilege(companyAdmin, raw, false, false, false);

        when(rolePrivilegeRepository.findByRole(companyAdmin))
                .thenReturn(List.of(existingInvPriv, existingMenuMgmtPriv, disabledRawPriv));
        when(rolePrivilegeRepository.findByRole(cashier))
                .thenReturn(List.of(new RolePrivilege(cashier, menu(1L, "Orders", "/res-orders", null), true, true, false)));
        when(rolePrivilegeRepository.save(any(RolePrivilege.class))).thenAnswer(i -> i.getArgument(0));

        DataInitializer.syncCompanyInventoryPrivileges(
                List.of(masterAdmin, companyAdmin, cashier),
                rolePrivilegeRepository,
                allMenus,
                newInvMenus,
                menuMgmt
        );

        // 1 re-enabled (raw) + 5 newly granted = 6 saves for companyAdmin; 0 for masterAdmin or cashier
        ArgumentCaptor<RolePrivilege> savedCaptor = ArgumentCaptor.forClass(RolePrivilege.class);
        verify(rolePrivilegeRepository, times(6)).save(savedCaptor.capture());
        assertTrue(savedCaptor.getAllValues().stream().allMatch(rp -> rp.getRole().equals(companyAdmin)));
        assertTrue(disabledRawPriv.getCanRead());
    }

    @Test
    @SuppressWarnings("unchecked")
    void menuControllerReturnsInventoryAndAllSevenSubmodulesInOrder() {
        Company company = new Company("Aakash Food Spicy", "Restaurant");
        company.setId(1L);
        Role companyAdmin = new Role("Company Admin", company);
        User user = new User("admin@aakash.com", "hashed");
        user.setCompany(company);
        user.setRole(companyAdmin);

        MenuItem inv = menu(4L, "Inventory", "#", null);
        MenuItem menuMgmt = menu(5L, "Menu Management", "/res-inventory", 4L);
        MenuItem raw = menu(6L, "Raw Materials", "/res-raw-materials", 4L);
        MenuItem storage = menu(7L, "Storage Management", "/res-storage-management", 4L);
        MenuItem recipes = menu(8L, "Recipes & Production", "/res-recipes", 4L);
        MenuItem vendors = menu(9L, "Vendors & Procurement", "/res-vendors", 4L);
        MenuItem waste = menu(10L, "Waste Management", "/res-waste", 4L);
        MenuItem reports = menu(11L, "Inventory Reports", "/res-inventory-reports", 4L);

        List<RolePrivilege> privs = List.of(reports, waste, vendors, recipes, storage, raw, menuMgmt, inv).stream()
                .map(m -> new RolePrivilege(companyAdmin, m, true, true, true))
                .toList();

        when(userRepository.findByEmail("admin@aakash.com")).thenReturn(Optional.of(user));
        when(rolePrivilegeRepository.findByRole(companyAdmin)).thenReturn(privs);

        ResponseEntity<?> res = menuController.getMyMenus("admin@aakash.com");
        assertEquals(200, res.getStatusCode().value());

        List<Map<String, Object>> body = (List<Map<String, Object>>) res.getBody();
        assertNotNull(body);
        assertEquals(8, body.size());
        assertEquals(List.of(
                "Inventory",
                "Menu Management",
                "Raw Materials",
                "Storage Management",
                "Recipes & Production",
                "Vendors & Procurement",
                "Waste Management",
                "Inventory Reports"
        ), body.stream().map(m -> (String) m.get("name")).toList());
        assertEquals(List.of(
                "#",
                "/res-inventory",
                "/res-raw-materials",
                "/res-storage-management",
                "/res-recipes",
                "/res-vendors",
                "/res-waste",
                "/res-inventory-reports"
        ), body.stream().map(m -> (String) m.get("route")).toList());
    }

    @Test
    void syncCompanyInventoryPrivilegesRestoresMissingOrDisabledStorageAndReportsWithDuplicates() {
        Company company = new Company("Aakash Food Spicy", "Restaurant");
        company.setId(1L);

        MenuItem inv = menu(4L, "Inventory", "#", null);
        MenuItem menuMgmt = menu(5L, "Menu Management", "/res-inventory", 4L);
        MenuItem raw = menu(6L, "Raw Materials", "/res-raw-materials", 4L);
        MenuItem storage = menu(7L, "Storage Management", "/res-storage-management", 4L);
        MenuItem recipes = menu(8L, "Recipes & Production", "/res-recipes", 4L);
        MenuItem vendors = menu(9L, "Vendors & Procurement", "/res-vendors", 4L);
        MenuItem waste = menu(10L, "Waste Management", "/res-waste", 4L);
        MenuItem reports = menu(11L, "Inventory Reports", "/res-inventory-reports", 4L);
        List<MenuItem> newInvMenus = List.of(raw, storage, recipes, vendors, waste, reports);
        List<MenuItem> allMenus = List.of(inv, menuMgmt, raw, storage, recipes, vendors, waste, reports);

        Role companyAdmin = new Role("Company Admin", company);
        RolePrivilege disabledStorage1 = new RolePrivilege(companyAdmin, storage, false, false, false);
        RolePrivilege disabledStorage2 = new RolePrivilege(companyAdmin, storage, false, false, false);

        when(rolePrivilegeRepository.findByRole(companyAdmin)).thenReturn(List.of(
                new RolePrivilege(companyAdmin, inv, true, true, true),
                new RolePrivilege(companyAdmin, menuMgmt, true, true, true),
                new RolePrivilege(companyAdmin, raw, true, true, true),
                new RolePrivilege(companyAdmin, recipes, true, true, true),
                new RolePrivilege(companyAdmin, vendors, true, true, true),
                new RolePrivilege(companyAdmin, waste, true, true, true),
                disabledStorage1,
                disabledStorage2
                // reports is completely missing
        ));
        when(rolePrivilegeRepository.save(any(RolePrivilege.class))).thenAnswer(i -> i.getArgument(0));

        DataInitializer.syncCompanyInventoryPrivileges(
                List.of(companyAdmin),
                rolePrivilegeRepository,
                allMenus,
                newInvMenus,
                menuMgmt
        );

        assertTrue(disabledStorage1.getCanRead());
        assertTrue(disabledStorage2.getCanRead());
        // 2 duplicate disabled Storage Management rows re-enabled + 1 missing Inventory Reports row created = 3 saves
        verify(rolePrivilegeRepository, times(3)).save(any(RolePrivilege.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void menuControllerCompanyAdminFallbackIncludesMissingStorageAndReports() {
        Company company = new Company("Aakash Food Spicy", "Restaurant");
        company.setId(1L);
        Role companyAdmin = new Role("Company Admin", company);
        User user = new User("admin@aakash.com", "hashed");
        user.setCompany(company);
        user.setRole(companyAdmin);

        MenuItem inv = menu(4L, "Inventory", "#", null);
        MenuItem menuMgmt = menu(5L, "Menu Management", "/res-inventory", 4L);
        MenuItem raw = menu(6L, "Raw Materials", "/res-raw-materials", 4L);
        MenuItem storage = menu(7L, "Storage Management", "/res-storage-management", 4L);
        MenuItem recipes = menu(8L, "Recipes & Production", "/res-recipes", 4L);
        MenuItem vendors = menu(9L, "Vendors & Procurement", "/res-vendors", 4L);
        MenuItem waste = menu(10L, "Waste Management", "/res-waste", 4L);
        MenuItem reports = menu(11L, "Inventory Reports", "/res-inventory-reports", 4L);

        when(userRepository.findByEmail("admin@aakash.com")).thenReturn(Optional.of(user));
        when(rolePrivilegeRepository.findByRole(companyAdmin)).thenReturn(List.of(
                new RolePrivilege(companyAdmin, inv, true, true, true),
                new RolePrivilege(companyAdmin, menuMgmt, true, true, true),
                new RolePrivilege(companyAdmin, raw, true, true, true),
                new RolePrivilege(companyAdmin, recipes, true, true, true),
                new RolePrivilege(companyAdmin, vendors, true, true, true),
                new RolePrivilege(companyAdmin, waste, true, true, true)
        ));
        when(menuItemRepository.findAll()).thenReturn(List.of(inv, menuMgmt, raw, storage, recipes, vendors, waste, reports));
        when(rolePrivilegeRepository.save(any(RolePrivilege.class))).thenAnswer(i -> i.getArgument(0));

        ResponseEntity<?> res = menuController.getMyMenus("admin@aakash.com");
        assertEquals(200, res.getStatusCode().value());

        List<Map<String, Object>> body = (List<Map<String, Object>>) res.getBody();
        assertNotNull(body);
        assertEquals(8, body.size());
        assertTrue(body.stream().anyMatch(m -> "/res-storage-management".equals(m.get("route"))));
        assertTrue(body.stream().anyMatch(m -> "/res-inventory-reports".equals(m.get("route"))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void customRoleWithMenuManagementReadRepairsDisabledStorageAndReportsWithoutDuplicates() {
        Company company = new Company("Aakash Food Spicy", "Restaurant");
        company.setId(1L);
        Role customOwnerRole = new Role("Restaurant Owner", company);
        User ownerUser = new User("owner@aakash.com", "hashed");
        ownerUser.setCompany(company);
        ownerUser.setRole(customOwnerRole);

        MenuItem inv = menu(4L, "Inventory", "#", null);
        MenuItem menuMgmt = menu(5L, "Menu Management", "/res-inventory", 4L);
        MenuItem raw = menu(6L, "Raw Materials", "/res-raw-materials", 4L);
        MenuItem storage = menu(7L, "Storage Management", "/res-storage-management", 4L);
        MenuItem recipes = menu(8L, "Recipes & Production", "/res-recipes", 4L);
        MenuItem vendors = menu(9L, "Vendors & Procurement", "/res-vendors", 4L);
        MenuItem waste = menu(10L, "Waste Management", "/res-waste", 4L);
        MenuItem reports = menu(11L, "Inventory Reports", "/res-inventory-reports", 4L);

        RolePrivilege disabledStorage = new RolePrivilege(customOwnerRole, storage, false, false, false);
        RolePrivilege dupRaw1 = new RolePrivilege(customOwnerRole, raw, true, true, true);
        RolePrivilege dupRaw2 = new RolePrivilege(customOwnerRole, raw, true, true, true);

        when(userRepository.findByEmail("owner@aakash.com")).thenReturn(Optional.of(ownerUser));
        when(rolePrivilegeRepository.findByRole(customOwnerRole)).thenReturn(List.of(
                new RolePrivilege(customOwnerRole, inv, true, true, true),
                new RolePrivilege(customOwnerRole, menuMgmt, true, true, true),
                dupRaw1, dupRaw2,
                disabledStorage,
                new RolePrivilege(customOwnerRole, recipes, true, true, true),
                new RolePrivilege(customOwnerRole, vendors, true, true, true),
                new RolePrivilege(customOwnerRole, waste, true, true, true)
        ));
        when(menuItemRepository.findAll()).thenReturn(List.of(inv, menuMgmt, raw, storage, recipes, vendors, waste, reports));
        when(rolePrivilegeRepository.save(any(RolePrivilege.class))).thenAnswer(i -> i.getArgument(0));

        ResponseEntity<?> res = menuController.getMyMenus("owner@aakash.com");
        assertEquals(200, res.getStatusCode().value());

        List<Map<String, Object>> body = (List<Map<String, Object>>) res.getBody();
        assertNotNull(body);
        assertEquals(8, body.size());
        assertTrue(disabledStorage.getCanRead());
        assertEquals(List.of(
                "/res-inventory",
                "/res-raw-materials",
                "/res-storage-management",
                "/res-recipes",
                "/res-vendors",
                "/res-waste",
                "/res-inventory-reports"
        ), body.stream().skip(1).map(m -> (String) m.get("route")).toList());
    }

    @Test
    void getOrCreateMenuReusesExistingRouteAndRepairsDisabledParent() {
        MenuItem legacyStorage = menu(99L, "Old Storage", "/res-storage-management", 999L);
        legacyStorage.setIsMasterEnabled(false);

        when(menuItemRepository.findAll()).thenReturn(List.of(legacyStorage));
        when(menuItemRepository.save(any(MenuItem.class))).thenAnswer(i -> i.getArgument(0));

        MenuItem repaired = DataInitializer.getOrCreateMenu(
                menuItemRepository, "Storage Management", "/res-storage-management", "warehouse", "Restaurant", 4L);

        assertEquals(99L, repaired.getId());
        assertEquals("Storage Management", repaired.getName());
        assertEquals(4L, repaired.getParentId());
        assertTrue(repaired.getIsMasterEnabled());
    }

    @Test
    @SuppressWarnings("unchecked")
    void masterAdminIsExcludedFromCompanyInventoryAutoGrant() {
        Role masterAdmin = new Role("Master Admin", null);
        User masterUser = new User("ceo@rollintechno.in", "hashed");
        masterUser.setRole(masterAdmin);
        masterUser.setCompany(null);

        when(userRepository.findByEmail("ceo@rollintechno.in")).thenReturn(Optional.of(masterUser));
        when(rolePrivilegeRepository.findByRole(masterAdmin)).thenReturn(List.of());

        ResponseEntity<?> res = menuController.getMyMenus("ceo@rollintechno.in");
        assertEquals(200, res.getStatusCode().value());
        List<Map<String, Object>> body = (List<Map<String, Object>>) res.getBody();
        assertNotNull(body);
        assertTrue(body.isEmpty());
        verify(rolePrivilegeRepository, never()).save(any());
    }
}
