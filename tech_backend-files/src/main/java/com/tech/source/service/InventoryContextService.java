package com.tech.source.service;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.model.Role;
import com.tech.source.model.RolePrivilege;
import com.tech.source.model.User;
import com.tech.source.repository.BranchRepository;
import com.tech.source.repository.RolePrivilegeRepository;
import com.tech.source.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves the authenticated user's company, branch, and role-based inventory permissions
 * to enforce strict multi-tenant data isolation and server-side RBAC across all inventory modules.
 */
@Service
public class InventoryContextService {

    private final UserRepository userRepository;
    private final BranchRepository branchRepository;

    @Autowired(required = false)
    private RolePrivilegeRepository rolePrivilegeRepository;

    public InventoryContextService(UserRepository userRepository, BranchRepository branchRepository) {
        this.userRepository = userRepository;
        this.branchRepository = branchRepository;
    }

    public String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "system";
    }

    public Optional<User> currentUser() {
        String email = currentUsername();
        if (email == null || email.isBlank() || "system".equals(email) || "anonymousUser".equals(email)) {
            return Optional.empty();
        }
        return userRepository.findByEmail(email);
    }

    public String currentUserRoleName() {
        return currentUser()
                .map(User::getRole)
                .map(Role::getName)
                .orElse("Unknown");
    }

    public Company requireCompany() {
        String email = currentUsername();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found: " + email));
        if (user.getCompany() != null) {
            return user.getCompany();
        }
        if (user.getRole() != null && user.getRole().getCompany() != null) {
            return user.getRole().getCompany();
        }
        throw new IllegalStateException("No company associated with user: " + email);
    }

    public boolean isCurrentUserCompanyAdmin() {
        String email = currentUsername();
        return userRepository.findByEmail(email)
                .map(User::getRole)
                .map(r -> r.getName() != null && !("master admin".equalsIgnoreCase(r.getName()))
                        && (r.getName().toLowerCase(Locale.ROOT).contains("admin")
                            || r.getName().toLowerCase(Locale.ROOT).contains("owner")))
                .orElse(false);
    }

    public Set<InventoryPermission> resolvePermissions(User user) {
        if (user == null || user.getRole() == null || user.getRole().getName() == null) {
            return EnumSet.noneOf(InventoryPermission.class);
        }
        String roleName = user.getRole().getName().trim().toLowerCase(Locale.ROOT);
        if ("master admin".equals(roleName)) {
            return EnumSet.noneOf(InventoryPermission.class);
        }

        EnumSet<InventoryPermission> perms = EnumSet.noneOf(InventoryPermission.class);

        if (roleName.contains("owner") || roleName.contains("admin")) {
            return EnumSet.allOf(InventoryPermission.class);
        }

        if (roleName.contains("manager")) {
            perms.addAll(EnumSet.of(
                    InventoryPermission.VIEW_INVENTORY,
                    InventoryPermission.MANAGE_MATERIALS,
                    InventoryPermission.ADJUST_STOCK,
                    InventoryPermission.MANAGE_STORAGE,
                    InventoryPermission.TRANSFER_STOCK,
                    InventoryPermission.MANAGE_RECIPES,
                    InventoryPermission.APPROVE_RECIPES,
                    InventoryPermission.MANAGE_PRODUCTION,
                    InventoryPermission.RECORD_WASTE,
                    InventoryPermission.REVIEW_VARIANCE,
                    InventoryPermission.CREATE_PO,
                    InventoryPermission.APPROVE_PO,
                    InventoryPermission.SEND_WHATSAPP,
                    InventoryPermission.UPLOAD_INVOICE,
                    InventoryPermission.RECEIVE_GOODS,
                    InventoryPermission.VERIFY_INVOICE_DISCREPANCY,
                    InventoryPermission.VIEW_FINANCIAL_REPORTS,
                    InventoryPermission.MANAGE_DISH_IMAGES
            ));
        } else if (roleName.contains("chef") || roleName.contains("cook") || roleName.contains("kitchen")) {
            perms.addAll(EnumSet.of(
                    InventoryPermission.VIEW_INVENTORY,
                    InventoryPermission.MANAGE_PRODUCTION,
                    InventoryPermission.RECORD_WASTE
            ));
        } else if (roleName.contains("store") || roleName.contains("keeper") || roleName.contains("inventory")) {
            perms.addAll(EnumSet.of(
                    InventoryPermission.VIEW_INVENTORY,
                    InventoryPermission.TRANSFER_STOCK,
                    InventoryPermission.UPLOAD_INVOICE,
                    InventoryPermission.RECEIVE_GOODS,
                    InventoryPermission.CREATE_PO
            ));
        } else if (roleName.contains("cashier") || roleName.contains("waiter") || roleName.contains("pos") || roleName.contains("staff")) {
            perms.add(InventoryPermission.VIEW_INVENTORY);
        } else {
            perms.add(InventoryPermission.VIEW_INVENTORY);
        }

        // Apply RolePrivilege grants for custom roles (respecting strict segregation of duties)
        if (rolePrivilegeRepository != null) {
            List<RolePrivilege> privs = rolePrivilegeRepository.findByRole(user.getRole());
            for (RolePrivilege rp : privs) {
                if (rp.getMenuItem() == null || rp.getMenuItem().getFrontendRoute() == null) {
                    continue;
                }
                String route = rp.getMenuItem().getFrontendRoute().trim().toLowerCase(Locale.ROOT);
                if (Boolean.TRUE.equals(rp.getCanRead())) {
                    perms.add(InventoryPermission.VIEW_INVENTORY);
                }
                if (Boolean.TRUE.equals(rp.getCanWrite())) {
                    switch (route) {
                        case "/res-raw-materials" -> perms.add(InventoryPermission.MANAGE_MATERIALS);
                        case "/res-storage-management" -> {
                            perms.add(InventoryPermission.MANAGE_STORAGE);
                            perms.add(InventoryPermission.TRANSFER_STOCK);
                        }
                        case "/res-recipes" -> {
                            perms.add(InventoryPermission.MANAGE_RECIPES);
                            perms.add(InventoryPermission.MANAGE_PRODUCTION);
                        }
                        case "/res-vendors" -> {
                            perms.add(InventoryPermission.CREATE_PO);
                            perms.add(InventoryPermission.UPLOAD_INVOICE);
                            perms.add(InventoryPermission.RECEIVE_GOODS);
                        }
                        case "/res-waste" -> perms.add(InventoryPermission.RECORD_WASTE);
                        default -> {}
                    }
                }
            }
        }
        return perms;
    }

    public Set<InventoryPermission> getPermissionsForCurrentUser() {
        return currentUser().map(this::resolvePermissions).orElse(EnumSet.noneOf(InventoryPermission.class));
    }

    public boolean hasPermission(InventoryPermission permission) {
        return getPermissionsForCurrentUser().contains(permission);
    }

    public void requirePermission(InventoryPermission permission) {
        User user = currentUser().orElseThrow(() -> new SecurityException("Authentication required."));
        Set<InventoryPermission> perms = resolvePermissions(user);
        if (!perms.contains(permission)) {
            throw new SecurityException("Access denied: role '" + currentUserRoleName()
                    + "' lacks permission " + permission.name());
        }
    }

    public Branch resolveBranch(Company company, HttpServletRequest request) {
        Branch userBranch = currentUser().map(User::getBranch).orElse(null);

        if (request == null) {
            if (userBranch != null) {
                validateBranchCompany(company, userBranch);
            }
            return userBranch;
        }

        String header = request.getHeader("X-Branch-Id");
        if (header == null || header.isBlank() || "global".equalsIgnoreCase(header.trim())) {
            if (userBranch != null) {
                validateBranchCompany(company, userBranch);
                return userBranch;
            }
            return null;
        }
        try {
            Long branchId = Long.parseLong(header.trim());
            Branch branch = branchRepository.findById(branchId)
                    .orElseThrow(() -> new IllegalArgumentException("Branch not found: " + branchId));
            validateBranchCompany(company, branch);
            if (userBranch != null && !userBranch.getId().equals(branch.getId())) {
                throw new SecurityException("Branch access denied: user is assigned to branch " + userBranch.getName());
            }
            return branch;
        } catch (NumberFormatException ignored) {
            return userBranch;
        }
    }

    private void validateBranchCompany(Company company, Branch branch) {
        if (branch.getCompany() == null || company == null || !branch.getCompany().getId().equals(company.getId())) {
            throw new SecurityException("Cross-company branch access denied.");
        }
    }
}
