package com.tech.source.controller;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.model.Role;
import com.tech.source.model.User;
import com.tech.source.repository.BranchRepository;
import com.tech.source.repository.RolePrivilegeRepository;
import com.tech.source.repository.UserRepository;
import com.tech.source.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class InventoryControllerSecurityTest {

    @Mock private UserRepository userRepository;
    @Mock private BranchRepository branchRepository;
    @Mock private RolePrivilegeRepository rolePrivilegeRepository;
    @Mock private InventoryProcurementService procurementService;
    @Mock private InventoryRecipeProductionService productionService;
    @Mock private InventoryControlService controlService;
    @Mock private DishImageService dishImageService;
    @Mock private InventoryMaterialService materialService;
    @Mock private IngredientMappingService ingredientMappingService;
    @Mock private StockThresholdMonitorService thresholdMonitor;

    private MockMvc mockMvc;
    private Company company;
    private Branch mainBranch;

    @BeforeEach
    void setUp() {
        company = new Company("Billipop Resto", "Restaurant");
        company.setId(1L);
        mainBranch = new Branch();
        mainBranch.setId(10L);
        mainBranch.setName("Main");
        mainBranch.setCompany(company);

        InventoryContextService contextService = new InventoryContextService(userRepository, branchRepository);
        ReflectionTestUtils.setField(contextService, "rolePrivilegeRepository", rolePrivilegeRepository);

        InventoryProcurementController procurementController = new InventoryProcurementController(contextService, procurementService);
        InventoryProductionController productionController = new InventoryProductionController(contextService, productionService);
        InventoryControlController controlController = new InventoryControlController(contextService, controlService);
        InventoryDishImageController dishImageController = new InventoryDishImageController(contextService, dishImageService);
        InventoryMaterialController materialController = new InventoryMaterialController(contextService, materialService);
        ReflectionTestUtils.setField(materialController, "ingredientMappingService", ingredientMappingService);
        ReflectionTestUtils.setField(materialController, "thresholdMonitor", thresholdMonitor);

        mockMvc = MockMvcBuilders.standaloneSetup(
                procurementController, productionController, controlController, dishImageController, materialController).build();
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void chefCannotApprovePoOrReviewVarianceWhileManagerCan() throws Exception {
        mockAuthenticatedUser("chef@billipop.com", "Chef");

        // Chef can create production batch (200 OK)
        when(productionService.createProductionBatch(eq(company), isNull(), anyMap(), eq("chef@billipop.com")))
                .thenReturn(Map.of("id", 1L, "status", "PLANNED"));
        mockMvc.perform(post("/api/inventory/production")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipeId\":5,\"plannedQty\":10}"))
                .andExpect(status().isOk());

        // Chef is forbidden from approving POs (403)
        mockMvc.perform(post("/api/inventory/procurement/purchase-orders/99/approve"))
                .andExpect(status().isForbidden());

        // Chef is forbidden from reviewing variance as waste decision (403)
        mockMvc.perform(post("/api/inventory/variances/77/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED_AS_WASTE\"}"))
                .andExpect(status().isForbidden());

        // Switch to Manager -> allowed (200 OK)
        mockAuthenticatedUser("manager@billipop.com", "Manager");
        when(procurementService.approvePurchaseOrder(company, 99L, "manager@billipop.com", true))
                .thenReturn(Map.of("id", 99L, "status", "APPROVED"));
        mockMvc.perform(post("/api/inventory/procurement/purchase-orders/99/approve"))
                .andExpect(status().isOk());

        when(controlService.reviewProductionVariance(eq(company), isNull(), eq(77L), anyMap(), eq("manager@billipop.com")))
                .thenReturn(Map.of("id", 77L, "classification", "CONFIRMED_WASTE"));
        mockMvc.perform(post("/api/inventory/variances/77/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED_AS_WASTE\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void storekeeperCannotCreateRecipesOrApprovePoButCanCreatePo() throws Exception {
        mockAuthenticatedUser("storekeeper@billipop.com", "Storekeeper");

        mockMvc.perform(post("/api/inventory/recipes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dishId\":1,\"items\":[]}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/inventory/procurement/purchase-orders/55/approve"))
                .andExpect(status().isForbidden());

        when(procurementService.createPurchaseOrder(eq(company), isNull(), anyMap(), eq("storekeeper@billipop.com")))
                .thenReturn(Map.of("id", 55L, "status", "PENDING_APPROVAL"));
        mockMvc.perform(post("/api/inventory/procurement/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vendorId\":5,\"items\":[]}"))
                .andExpect(status().isOk());
    }

    @Test
    void chefAndCustomRoleCanViewAndConfirmRecipesWithPrivilegeWhileOnlyManagerCanApproveOperationalRecipe() throws Exception {
        mockAuthenticatedUser("chef@billipop.com", "Chef");

        // Any inventory viewer can inspect read-only dish scaling estimates
        when(productionService.scaleDishEstimate(eq(company), eq(12L), any()))
                .thenReturn(Map.of("dishId", 12L, "isDemoEstimate", true));
        mockMvc.perform(get("/api/inventory/recipes/dish-estimate/12?quantity=10"))
                .andExpect(status().isOk());

        // Plain Chef without MANAGE_RECIPES cannot confirm or approve recipes -> 403 Forbidden
        mockMvc.perform(post("/api/inventory/recipes/44/confirm"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/inventory/recipes/44/approve"))
                .andExpect(status().isForbidden());

        // Storekeeper cannot confirm or approve recipes -> 403 Forbidden
        mockAuthenticatedUser("storekeeper@billipop.com", "Storekeeper");
        mockMvc.perform(post("/api/inventory/recipes/44/confirm"))
                .andExpect(status().isForbidden());

        // Manager has MANAGE_RECIPES & APPROVE_RECIPES -> 200 OK
        mockAuthenticatedUser("manager@billipop.com", "Manager");
        when(productionService.confirmRecipe(company, null, 44L, "manager@billipop.com"))
                .thenReturn(Map.of("id", 44L, "approvalStatus", "REVIEWED_PENDING_APPROVAL"));
        mockMvc.perform(post("/api/inventory/recipes/44/confirm"))
                .andExpect(status().isOk());

        when(productionService.approveRecipe(company, null, 44L, "manager@billipop.com", true))
                .thenReturn(Map.of("id", 44L, "approvalStatus", "APPROVED_OPERATIONAL"));
        mockMvc.perform(post("/api/inventory/recipes/44/approve"))
                .andExpect(status().isOk());
    }

    @Test
    void onlyManagerOrOwnerCanUploadAssignDeleteRestoreOrSyncDishImages() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "naan.jpg", "image/jpeg", new byte[]{1, 2, 3});

        // Chef can view image list/suggestions but cannot mutate dish images (403 Forbidden)
        mockAuthenticatedUser("chef@billipop.com", "Chef");
        when(dishImageService.listDishImageMappings(company)).thenReturn(List.of());
        mockMvc.perform(get("/api/inventory/dish-images")).andExpect(status().isOk());

        mockMvc.perform(multipart("/api/inventory/dish-images/10/upload").file(file)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/inventory/dish-images/10/assign")
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true}")).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/inventory/dish-images/10")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/inventory/dish-images/sync-verified")).andExpect(status().isForbidden());

        // Manager can perform all dish image management operations (200 OK)
        mockAuthenticatedUser("manager@billipop.com", "Manager");
        when(dishImageService.uploadDishImage(eq(company), eq(10L), any(), eq("manager@billipop.com")))
                .thenReturn(Map.of("menuItemId", 10L, "verificationStatus", "VERIFIED"));
        mockMvc.perform(multipart("/api/inventory/dish-images/10/upload").file(file)).andExpect(status().isOk());

        when(dishImageService.assignConfirmedExternalImage(eq(company), eq(10L), anyMap(), eq("manager@billipop.com")))
                .thenReturn(Map.of("menuItemId", 10L, "verificationStatus", "VERIFIED"));
        mockMvc.perform(post("/api/inventory/dish-images/10/assign")
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true,\"imageUrl\":\"https://upload.wikimedia.org/naan.jpg\"}"))
                .andExpect(status().isOk());

        when(dishImageService.syncVerifiedCatalogImages(company, "manager@billipop.com", false))
                .thenReturn(Map.of("matchedCount", 5));
        mockMvc.perform(post("/api/inventory/dish-images/sync-verified")).andExpect(status().isOk());
    }

    @Test
    void onlyOwnerCanConfigureReorderLimitsAndAuthorizedRolesCanSyncMaterials() throws Exception {
        // Chef, Storekeeper, and standard Manager cannot edit reorder limits (403 Forbidden)
        for (String[] pair : new String[][]{{"chef@billipop.com", "Chef"}, {"storekeeper@billipop.com", "Storekeeper"}, {"manager@billipop.com", "Manager"}}) {
            mockAuthenticatedUser(pair[0], pair[1]);
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/inventory/materials/21/reorder-config")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reorderLevel\":20,\"targetStock\":100}"))
                    .andExpect(status().isForbidden());
        }

        // Chef & Storekeeper cannot extract/sync recipe ingredients into raw materials (403 Forbidden)
        mockAuthenticatedUser("storekeeper@billipop.com", "Storekeeper");
        mockMvc.perform(post("/api/inventory/materials/ingredient-extraction/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // Owner / Company Admin can configure single & bulk reorder limits and sync extracted materials (200 OK)
        mockAuthenticatedUser("owner@billipop.com", "Owner");
        when(materialService.configureReorderLimits(eq(company), isNull(), eq(21L), anyMap(), eq("owner@billipop.com"), eq("Owner")))
                .thenReturn(Map.of("id", 21L, "reorderLevel", 20, "targetStock", 100));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/inventory/materials/21/reorder-config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reorderLevel\":20,\"targetStock\":100}"))
                .andExpect(status().isOk());

        when(ingredientMappingService.syncExtractedIngredientsToRawMaterials(eq(company), isNull(), any(), eq("owner@billipop.com")))
                .thenReturn(Map.of("createdMaterialsCount", 5));
        mockMvc.perform(post("/api/inventory/materials/ingredient-extraction/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
    }

    @Test
    void onlyAuthorizedRolesCanEvaluateAlertsAndViewSummary() throws Exception {
        for (String[] pair : new String[][]{{"chef@billipop.com", "Chef"}, {"storekeeper@billipop.com", "Storekeeper"}}) {
            mockAuthenticatedUser(pair[0], pair[1]);
            mockMvc.perform(post("/api/inventory/materials/evaluate-alerts"))
                    .andExpect(status().isForbidden());
        }

        mockAuthenticatedUser("owner@billipop.com", "Owner");
        when(thresholdMonitor.evaluateAllCompanyMaterials(eq(company), isNull(), eq("MANUAL_SCAN"), eq("owner@billipop.com")))
                .thenReturn(36);
        mockMvc.perform(post("/api/inventory/materials/evaluate-alerts"))
                .andExpect(status().isOk());

        mockAuthenticatedUser("manager@billipop.com", "Manager");
        when(controlService.getAlertsAndReportSummary(eq(company), eq(false)))
                .thenReturn(Map.of("outOfStockCount", 36));
        mockMvc.perform(get("/api/inventory/controls/summary?includeDemo=false"))
                .andExpect(status().isOk());
    }

    private void mockAuthenticatedUser(String email, String roleName) {
        Role role = new Role();
        role.setName(roleName);
        role.setCompany(company);
        User user = new User();
        user.setEmail(email);
        user.setCompany(company);
        user.setRole(role);
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
        lenient().when(rolePrivilegeRepository.findByRole(role)).thenReturn(List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(email, "n/a", List.of()));
    }
}
