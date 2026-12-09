package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IngredientMappingAndReorderWorkflowTest {

    @Mock private InvRecipeRepository recipeRepo;
    @Mock private InvRecipeVersionRepository recipeVersionRepo;
    @Mock private InvMaterialRepository materialRepo;
    @Mock private InvMaterialCategoryRepository categoryRepo;
    @Mock private DishRepository dishRepo;
    @Mock private InvVendorRepository vendorRepo;
    @Mock private InvVendorMaterialPriceRepository vendorPriceRepo;
    @Mock private InvStorageLocationRepository locationRepo;
    @Mock private InvLocationStockRepository locationStockRepo;
    @Mock private InvStockBatchRepository batchRepo;
    @Mock private InvStockMovementRepository movementRepo;
    @Mock private InvPurchaseOrderRepository poRepo;
    @Mock private InvPoHistoryRepository poHistoryRepo;
    @Mock private InvGoodsReceiptRepository grnRepo;
    @Mock private InvVendorPaymentRepository paymentRepo;
    @Mock private InvVendorInvoiceRepository invoiceRepo;
    @Mock private InvProductionBatchRepository productionRepo;
    @Mock private InvWasteEntryRepository wasteRepo;
    @Mock private InvStockAuditRepository stockAuditRepo;
    @Mock private InvAuditLogRepository auditLogRepo;
    @Mock private InvWhatsappLogRepository whatsappLogRepo;

    private InventoryAuditService auditService;
    private StockThresholdMonitorService thresholdMonitor;
    private InventoryLedgerService ledgerService;
    private IngredientMappingService mappingService;
    private InventoryMaterialService materialService;
    private InventoryProcurementService procurementService;
    private InventoryControlService controlService;
    private WhatsAppNotificationService whatsAppService;

    private Company company;
    private Branch mainBranch;
    private InvStorageLocation kitchenStore;

    @BeforeEach
    void setUp() {
        company = new Company("Billipop Spice House", "Restaurant");
        company.setId(1L);

        mainBranch = new Branch();
        mainBranch.setId(10L);
        mainBranch.setName("Main Branch");
        mainBranch.setCompany(company);

        kitchenStore = new InvStorageLocation();
        kitchenStore.setId(100L);
        kitchenStore.setCompany(company);
        kitchenStore.setBranch(mainBranch);
        kitchenStore.setName("Main Kitchen Store");

        auditService = new InventoryAuditService(auditLogRepo);
        thresholdMonitor = new StockThresholdMonitorService(materialRepo, poRepo);
        ReflectionTestUtils.setField(thresholdMonitor, "productionRepository", productionRepo);
        ReflectionTestUtils.setField(thresholdMonitor, "vendorPriceRepository", vendorPriceRepo);
        ReflectionTestUtils.setField(thresholdMonitor, "locationStockRepository", locationStockRepo);
        ReflectionTestUtils.setField(thresholdMonitor, "poHistoryRepository", poHistoryRepo);
        ReflectionTestUtils.setField(thresholdMonitor, "auditLogRepository", auditLogRepo);
        ReflectionTestUtils.setField(thresholdMonitor, "auditService", auditService);

        ledgerService = new InventoryLedgerService(materialRepo, locationStockRepo, batchRepo, movementRepo);
        ReflectionTestUtils.setField(ledgerService, "thresholdMonitor", thresholdMonitor);

        mappingService = new IngredientMappingService(recipeRepo, materialRepo, categoryRepo, dishRepo);
        ReflectionTestUtils.setField(mappingService, "recipeVersionRepository", recipeVersionRepo);
        ReflectionTestUtils.setField(mappingService, "auditService", auditService);
        ReflectionTestUtils.setField(mappingService, "auditLogRepository", auditLogRepo);
        ReflectionTestUtils.setField(mappingService, "thresholdMonitor", thresholdMonitor);

        materialService = new InventoryMaterialService(
                categoryRepo, materialRepo, vendorRepo, locationRepo, locationStockRepo, ledgerService);
        ReflectionTestUtils.setField(materialService, "auditService", auditService);
        ReflectionTestUtils.setField(materialService, "thresholdMonitor", thresholdMonitor);
        ReflectionTestUtils.setField(materialService, "recipeRepository", recipeRepo);
        ReflectionTestUtils.setField(materialService, "auditLogRepository", auditLogRepo);

        procurementService = new InventoryProcurementService(
                vendorRepo, vendorPriceRepo, poRepo, grnRepo, paymentRepo, materialRepo, locationRepo, ledgerService);
        ReflectionTestUtils.setField(procurementService, "poHistoryRepository", poHistoryRepo);
        ReflectionTestUtils.setField(procurementService, "productionRepository", productionRepo);
        ReflectionTestUtils.setField(procurementService, "invoiceRepository", invoiceRepo);
        ReflectionTestUtils.setField(procurementService, "auditService", auditService);
        ReflectionTestUtils.setField(procurementService, "thresholdMonitor", thresholdMonitor);

        controlService = new InventoryControlService(
                wasteRepo, stockAuditRepo, movementRepo, batchRepo, materialRepo,
                locationRepo, locationStockRepo, vendorPriceRepo, ledgerService);
        ReflectionTestUtils.setField(controlService, "poRepository", poRepo);
        ReflectionTestUtils.setField(controlService, "productionRepository", productionRepo);
        ReflectionTestUtils.setField(controlService, "thresholdMonitor", thresholdMonitor);
        ReflectionTestUtils.setField(controlService, "auditService", auditService);

        whatsAppService = new WhatsAppNotificationService(whatsappLogRepo, poRepo);
        ReflectionTestUtils.setField(whatsAppService, "poHistoryRepository", poHistoryRepo);
        ReflectionTestUtils.setField(whatsAppService, "auditService", auditService);
    }

    @Test
    void extracts21RecipesNormalizesReusesExistingCreatesMissingWithZeroStockAndFlagsAmbiguousIdempotently() {
        List<InvMaterial> materialStore = new ArrayList<>();
        AtomicLong matSeq = new AtomicLong(10L);

        InvMaterial existingPotato = new InvMaterial();
        existingPotato.setId(matSeq.getAndIncrement());
        existingPotato.setCompany(company);
        existingPotato.setName("Potato");
        existingPotato.setPurchaseUnit("kg");
        existingPotato.setConsumptionUnit("gram");
        existingPotato.setConversionFactor(new BigDecimal("1000"));
        existingPotato.setCurrentStock(new BigDecimal("15000"));
        materialStore.add(existingPotato);

        List<InvMaterialCategory> categoryStore = new ArrayList<>();
        AtomicLong catSeq = new AtomicLong(1L);

        List<Dish> dishes = new ArrayList<>();
        List<InvRecipe> recipes = new ArrayList<>();
        AtomicLong itemSeq = new AtomicLong(100L);

        String[][] specs = new String[][]{
                {"Crispy French Fries", "Potato, Cooking Oil, Seasoning & Salt"},
                {"Paneer Butter Masala", "Paneer, Butter, Tomato, Onion"},
                {"Butter Chicken", "Chicken, Butter, Tomato, Cream"},
                {"Veg Dum Biryani", "Basmati Rice, Onion, Curd, Oil"},
                {"Chicken Biryani", "Basmati Rice, Chicken, Onion, Curd"},
                {"Butter Garlic Naan", "Refined Flour, Butter, Garlic & Coriander"},
                {"Tandoori Roti", "Wheat Flour, Curd"},
                {"Dal Makhani", "Black Lentil, Butter, Cream, Tomato"},
                {"Palak Paneer", "Spinach, Paneer, Onion, Tomato"},
                {"Kadai Paneer", "Paneer, Capsicum, Tomato, Onion"},
                {"Aloo Gobi", "potato , Cauliflower, Onion"},
                {"Gobi Manchurian", "Cauliflower, Cooking Oil, Soy Sauce"},
                {"Chicken Tikka", "Chicken, Curd, Mustard Oil"},
                {"Chilli Paneer", "Paneer, Capsicum, Soy Sauce"},
                {"Egg Fried Rice", "Basmati Rice, Egg, Cooking Oil"},
                {"Masala Dosa", "Dosa Batter, Potato"},
                {"Jeera Rice", "Basmati Rice, Cumin Seed, Butter"},
                {"Prawn Curry", "Prawn, Coconut Milk, Onion, Tomato"},
                {"Mushroom Masala", "Mushroom, Onion, Tomato, Cream"},
                {"Mutton Rogan Josh", "Mutton, Curd, Mustard Oil, Onion"},
                {"Gulab Jamun", "Khoya, Sugar, Cardamom"}
        };

        for (int i = 0; i < specs.length; i++) {
            Dish d = new Dish();
            d.setId((long) (i + 1));
            d.setCompany(company);
            d.setName(specs[i][0]);
            d.setPrice(new BigDecimal("220.00"));
            dishes.add(d);

            InvRecipe r = new InvRecipe();
            r.setId((long) (500 + i));
            r.setCompany(company);
            r.setDish(d);
            r.setYieldQuantity(BigDecimal.ONE);
            r.setYieldUnit("kg");
            r.setRecipeStatus("ESTIMATED_NEEDS_CONFIRMATION");
            r.setIsDemoEstimate(true);
            r.setIsActive(true);
            for (String ing : specs[i][1].split(",")) {
                InvRecipeItem it = new InvRecipeItem();
                it.setId(itemSeq.getAndIncrement());
                it.setRecipe(r);
                it.setIngredientName(ing);
                it.setQuantity(new BigDecimal("150"));
                it.setQuantityPerServing(new BigDecimal("150"));
                it.setUnit("g");
                it.setPrepLossPercent(new BigDecimal("5"));
                it.setPreparationNotes("Demo prep note for " + ing.trim());
                it.setEstimatedUnitPrice(new BigDecimal("0.20"));
                it.setPriceSource("ILLUSTRATIVE_DEMO");
                r.getItems().add(it);
            }
            recipes.add(r);
        }

        when(recipeRepo.findByCompanyOrderByUpdatedAtDesc(company)).thenReturn(recipes);
        when(materialRepo.findByCompanyOrderByNameAsc(company)).thenAnswer(inv -> new ArrayList<>(materialStore));
        when(dishRepo.findByCompany(company)).thenReturn(dishes);
        when(categoryRepo.findByCompanyAndNameIgnoreCase(eq(company), anyString())).thenAnswer(inv -> {
            String cname = inv.getArgument(1);
            return categoryStore.stream().filter(c -> c.getName().equalsIgnoreCase(cname)).findFirst();
        });
        when(categoryRepo.save(any(InvMaterialCategory.class))).thenAnswer(inv -> {
            InvMaterialCategory c = inv.getArgument(0);
            if (c.getId() == null) c.setId(catSeq.getAndIncrement());
            categoryStore.add(c);
            return c;
        });
        when(materialRepo.save(any(InvMaterial.class))).thenAnswer(inv -> {
            InvMaterial m = inv.getArgument(0);
            if (m.getId() == null) {
                m.setId(matSeq.getAndIncrement());
                materialStore.add(m);
            }
            return m;
        });
        when(recipeRepo.save(any(InvRecipe.class))).thenAnswer(inv -> inv.getArgument(0));
        when(auditLogRepo.findTop200ByCompanyAndModuleOrderByCreatedAtDescIdDesc(company, "INGREDIENT_SYNC")).thenReturn(List.of());

        Map<String, Object> preview = mappingService.inspectIngredientExtraction(company, false);
        assertEquals(21, preview.get("inspectedRecipesCount"));
        assertEquals(21, preview.get("inspectedDishesCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> previewIngredients = (List<Map<String, Object>>) preview.get("ingredients");
        // Verify normalized deduplication ("Potato" and "potato " become 1 unique entry)
        assertEquals(1, previewIngredients.stream().filter(m -> "potato".equals(m.get("normalizedKey"))).count());

        // Execute automated extraction + raw material creation + recipe mapping
        Map<String, Object> syncRes = mappingService.syncExtractedIngredientsToRawMaterials(
                company, mainBranch, Map.of("idempotencyKey", "sync-run-1"), "owner@billipop.com");

        assertEquals(21, syncRes.get("inspectedRecipesCount"));
        assertTrue((Integer) syncRes.get("createdMaterialsCount") > 10);
        assertTrue((Integer) syncRes.get("linkedRecipeItemsCount") > 40);
        // Seasoning & Salt, Oil (ambiguous with Cooking Oil / Mustard Oil), Garlic & Coriander remain unmapped
        assertTrue((Integer) syncRes.get("ambiguousCount") >= 2);
        assertTrue((Integer) syncRes.get("needsMappingCount") >= 2);

        // Zero opening stock & no fabricated prices/vendors on newly created materials
        for (InvMaterial m : materialStore) {
            if (!m.getId().equals(existingPotato.getId())) {
                assertEquals(0, BigDecimal.ZERO.compareTo(m.getCurrentStock()), "New material must have 0 stock: " + m.getName());
                assertEquals(0, BigDecimal.ZERO.compareTo(m.getPurchasePrice()));
                assertEquals(0, BigDecimal.ZERO.compareTo(m.getAverageCost()));
                assertNull(m.getDefaultVendor());
                assertEquals(0, BigDecimal.ZERO.compareTo(m.getReorderLevel()));
            }
        }
        // Existing Potato stock was untouched (no deduction or fabrication) & potato was linked cleanly
        assertEquals(0, new BigDecimal("15000").compareTo(existingPotato.getCurrentStock()));
        verify(movementRepo, never()).save(any());
        verify(poRepo, never()).save(any());

        // Check Crispy French Fries: Potato -> Potato, Cooking Oil -> Cooking Oil, Seasoning & Salt -> remains unmapped NEEDS_MAPPING/AMBIGUOUS
        InvRecipe friesRecipe = recipes.get(0);
        assertEquals(existingPotato.getId(), friesRecipe.getItems().get(0).getMaterial().getId());
        assertEquals("MAPPED", friesRecipe.getItems().get(0).getMappingStatus());
        assertEquals(0, new BigDecimal("150").compareTo(friesRecipe.getItems().get(0).getQuantity()));
        assertEquals("g", friesRecipe.getItems().get(0).getUnit());
        assertEquals(0, new BigDecimal("5").compareTo(friesRecipe.getItems().get(0).getPrepLossPercent()));
        assertEquals("Cooking Oil", friesRecipe.getItems().get(1).getMaterial().getName());
        assertNull(friesRecipe.getItems().get(2).getMaterial(), "Uncertain ingredient Seasoning & Salt must not auto-link");
        assertNotEquals("MAPPED", friesRecipe.getItems().get(2).getMappingStatus());

        // Re-running sync must be completely idempotent with 0 duplicate raw materials
        int countAfterFirstRun = materialStore.size();
        Map<String, Object> secondRun = mappingService.syncExtractedIngredientsToRawMaterials(
                company, mainBranch, Map.of("idempotencyKey", "sync-run-2"), "owner@billipop.com");
        assertEquals(0, secondRun.get("createdMaterialsCount"));
        assertEquals(0, secondRun.get("linkedRecipeItemsCount"));
        assertEquals(countAfterFirstRun, materialStore.size());

        // Manual confirmation maps ambiguous Seasoning & Salt cleanly and persists reusable alias
        InvRecipeItem saltItem = friesRecipe.getItems().get(2);
        InvMaterial targetSaltMat = existingPotato; // or any confirmed raw material in store
        when(materialRepo.findByIdAndCompany(targetSaltMat.getId(), company)).thenReturn(Optional.of(targetSaltMat));
        Map<String, Object> mappedRes = mappingService.mapRecipeItemMaterial(
                company, mainBranch, saltItem.getId(),
                Map.of("materialId", targetSaltMat.getId(), "rememberMapping", true), "manager@billipop.com");
        assertEquals("MAPPED", mappedRes.get("mappingStatus"));
        assertEquals(targetSaltMat.getId(), saltItem.getMaterial().getId());
        assertTrue(targetSaltMat.getIngredientAliases().contains("|seasoning and salt|"));
    }

    @Test
    void reorderLimitsValidationConversionAuditAndThresholdMonitoringAndPoRecalculation() {
        InvVendor vendor = new InvVendor();
        vendor.setId(5L);
        vendor.setCompany(company);
        vendor.setName("Surya Grains");
        vendor.setWhatsappNumber("+919876543210");
        vendor.setWhatsappVerified(true);
        vendor.setLeadTimeDays(3);
        vendor.setIsActive(true);

        InvMaterial rice = new InvMaterial();
        rice.setId(21L);
        rice.setCompany(company);
        rice.setBranch(mainBranch);
        rice.setName("Basmati Rice");
        rice.setPurchaseUnit("kg");
        rice.setConsumptionUnit("kg");
        rice.setConversionFactor(BigDecimal.ONE);
        rice.setCurrentStock(new BigDecimal("25"));
        rice.setMinimumStock(new BigDecimal("10"));
        rice.setReorderLevel(new BigDecimal("20"));
        rice.setTargetStock(new BigDecimal("100"));
        rice.setMinOrderQty(BigDecimal.ONE);
        rice.setLeadTimeDays(2);
        rice.setDefaultVendor(vendor);
        rice.setDefaultLocation(kitchenStore);
        rice.setIsActive(true);

        when(materialRepo.findByIdAndCompany(21L, company)).thenReturn(Optional.of(rice));
        when(vendorRepo.findByIdAndCompany(5L, company)).thenReturn(Optional.of(vendor));
        when(materialRepo.save(any(InvMaterial.class))).thenAnswer(inv -> inv.getArgument(0));
        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(List.of(rice));

        // 1. Target stock <= reorder level is rejected
        assertThrows(IllegalArgumentException.class, () ->
                materialService.configureReorderLimits(company, mainBranch, 21L, Map.of(
                        "minimumStock", "10",
                        "reorderLevel", "20",
                        "targetStock", "20"
                ), "owner@billipop.com", "Owner"));

        // 2. Valid independent configuration + before/after audit log recorded
        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of());
        when(productionRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of());
        materialService.configureReorderLimits(company, mainBranch, 21L, Map.of(
                "minimumStock", "10",
                "reorderLevel", "20",
                "targetStock", "100",
                "defaultVendorId", 5L,
                "purchaseUnit", "kg",
                "conversionFactor", "1",
                "minOrderQty", "1",
                "leadTimeDays", "3"
        ), "owner@billipop.com", "Owner");
        verify(auditLogRepo, atLeastOnce()).save(argThat(a ->
                StockThresholdMonitorService.MODULE_REORDER_LIMITS.equals(a.getModule())
                        && "REORDER_LIMITS_UPDATED".equals(a.getAction())
                        && a.getBeforeState() != null && a.getAfterState() != null));

        // 3. Unit conversion verification (kg -> g, litre -> ml, dozen -> pcs)
        InvMaterial gramMat = new InvMaterial();
        gramMat.setName("Spice");
        gramMat.setConsumptionUnit("g");
        gramMat.setPurchaseUnit("kg");
        gramMat.setConversionFactor(new BigDecimal("1000"));
        assertEquals(0, new BigDecimal("2500").compareTo(
                InventoryRecipeProductionService.convertToConsumptionUnit(new BigDecimal("2.5"), "kg", gramMat)));

        InvMaterial pcsMat = new InvMaterial();
        pcsMat.setName("Egg");
        pcsMat.setConsumptionUnit("pcs");
        assertEquals(0, new BigDecimal("24").compareTo(
                InventoryRecipeProductionService.convertToConsumptionUnit(new BigDecimal("2"), "dozen", pcsMat)));

        // 4. Stock = 25 kg with Reorder = 20 kg -> NO alert and NO PO suggestion
        when(wasteRepo.findByCompanyOrderByRecordedAtDesc(company)).thenReturn(List.of());
        when(batchRepo.findByCompanyOrderByReceivedAtDesc(company)).thenReturn(List.of());
        Map<String, Object> summaryAt25 = controlService.getAlertsAndReportSummary(company);
        assertEquals(0, ((List<?>) summaryAt25.get("alerts")).size());
        assertEquals(0, ((List<?>) summaryAt25.get("poSuggestions")).size());

        // 5. Stock drops to 19 kg (below 20 kg) -> LOW_STOCK alert + SUGGESTED PO created automatically
        InvLocationStock locStock = new InvLocationStock();
        locStock.setCompany(company);
        locStock.setLocation(kitchenStore);
        locStock.setMaterial(rice);
        locStock.setQuantity(new BigDecimal("25"));
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, rice)).thenReturn(Optional.of(locStock));

        List<InvPurchaseOrder> savedPos = new ArrayList<>();
        AtomicLong poSeq = new AtomicLong(500L);
        when(poRepo.save(any(InvPurchaseOrder.class))).thenAnswer(inv -> {
            InvPurchaseOrder p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(poSeq.getAndIncrement());
                savedPos.add(p);
            }
            return p;
        });
        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenAnswer(inv -> new ArrayList<>(savedPos));

        ledgerService.deductStockFefo(company, mainBranch, rice, kitchenStore, new BigDecimal("6"),
                "PRODUCTION_DEDUCTION", "BATCH", 1L, "PRD-DED-1", "Used 6kg", "chef@billipop.com");

        assertEquals(0, new BigDecimal("19").compareTo(rice.getCurrentStock()));
        assertEquals(1, savedPos.size());
        assertEquals("SUGGESTED", savedPos.get(0).getStatus());
        // Suggested qty at 19kg avail, 0 onOrder, 0 reserved => 100 - 19 = 81kg
        assertEquals(0, new BigDecimal("81.00").compareTo(savedPos.get(0).getItems().get(0).getOrderedQty()));

        // 6. Repeated stock event (deduct another 1 kg to 18 kg) does NOT create a duplicate PO — recalculates existing SUGGESTED PO!
        ledgerService.deductStockFefo(company, mainBranch, rice, kitchenStore, new BigDecimal("1"),
                "WASTE", "WASTE", 2L, "WASTE-2", "Spillage 1kg", "chef@billipop.com");
        assertEquals(1, savedPos.size(), "Duplicate PO suggestion must be prevented");
        assertEquals(0, new BigDecimal("82.00").compareTo(savedPos.get(0).getItems().get(0).getOrderedQty()));

        // 7. Exact Part 8 calculation test with Open PO (OnOrder = 20 kg) & Reserved (5 kg) & Available = 18 kg => Target 100 - (18 + 20 - 5) = 67 kg
        InvPurchaseOrder approvedOpenPo = new InvPurchaseOrder();
        approvedOpenPo.setId(400L);
        approvedOpenPo.setCompany(company);
        approvedOpenPo.setStatus("APPROVED");
        InvPurchaseOrderItem approvedPoItem = new InvPurchaseOrderItem();
        approvedPoItem.setMaterial(rice);
        approvedPoItem.setOrderedQty(new BigDecimal("20"));
        approvedPoItem.setReceivedQty(BigDecimal.ZERO);
        approvedOpenPo.getItems().add(approvedPoItem);

        InvProductionBatch plannedBatch = new InvProductionBatch();
        plannedBatch.setCompany(company);
        plannedBatch.setStatus("PLANNED");
        InvProductionBatchItem resItem = new InvProductionBatchItem();
        resItem.setMaterial(rice);
        resItem.setExpectedQty(new BigDecimal("5"));
        plannedBatch.getItems().add(resItem);

        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(approvedOpenPo));
        when(productionRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(plannedBatch));
        StockThresholdMonitorService.MaterialStockPosition netPos = thresholdMonitor.computePosition(company, rice, null);
        assertEquals(0, new BigDecimal("67.00").compareTo(netPos.suggestedPurchaseQty()));

        // 8. Stock = 0 kg -> OUT_OF_STOCK alert
        rice.setCurrentStock(BigDecimal.ZERO);
        Map<String, Object> summaryAtZero = controlService.getAlertsAndReportSummary(company);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> alertsZero = (List<Map<String, Object>>) summaryAtZero.get("alerts");
        assertEquals(1, alertsZero.size());
        assertEquals("OUT_OF_STOCK", alertsZero.get(0).get("severity"));

        // 9. Stock changes before approval trigger recalculation on approvePurchaseOrder + Rejected PO cannot be sent via WhatsApp
        rice.setCurrentStock(new BigDecimal("18"));
        InvPurchaseOrder sugPo = savedPos.get(0);
        when(poRepo.findByIdAndCompany(sugPo.getId(), company)).thenReturn(Optional.of(sugPo));
        // OnOrder excl sugPo = 20 (approvedOpenPo), Reserved = 5 => recalc = 67 kg on approval
        Map<String, Object> approvedDto = procurementService.approvePurchaseOrder(company, sugPo.getId(), "manager@billipop.com", true);
        assertEquals("APPROVED", approvedDto.get("status"));
        assertEquals(0, new BigDecimal("67.00").compareTo(sugPo.getItems().get(0).getOrderedQty()));

        sugPo.setStatus("REJECTED");
        assertThrows(IllegalStateException.class, () ->
                whatsAppService.sendPurchaseOrderToVendor(company, mainBranch, sugPo.getId(), "manager@billipop.com"));
    }

    @Test
    void partialGoodsReceivingUpdatesStockOnlyForAcceptedQtyAndPreventsDuplicates() {
        InvVendor vendor = new InvVendor();
        vendor.setId(8L);
        vendor.setCompany(company);
        vendor.setName("Fresh Dairy");
        vendor.setIsActive(true);

        InvMaterial paneer = new InvMaterial();
        paneer.setId(33L);
        paneer.setCompany(company);
        paneer.setName("Paneer");
        paneer.setPurchaseUnit("kg");
        paneer.setConsumptionUnit("g");
        paneer.setConversionFactor(new BigDecimal("1000"));
        paneer.setCurrentStock(BigDecimal.ZERO);

        InvPurchaseOrder po = new InvPurchaseOrder();
        po.setId(77L);
        po.setCompany(company);
        po.setVendor(vendor);
        po.setStatus("APPROVED");
        InvPurchaseOrderItem poItem = new InvPurchaseOrderItem();
        poItem.setPurchaseOrder(po);
        poItem.setMaterial(paneer);
        poItem.setOrderedQty(new BigDecimal("50"));
        poItem.setReceivedQty(BigDecimal.ZERO);
        poItem.setUnitPrice(new BigDecimal("350"));
        po.getItems().add(poItem);

        InvLocationStock locStock = new InvLocationStock();
        locStock.setCompany(company);
        locStock.setLocation(kitchenStore);
        locStock.setMaterial(paneer);
        locStock.setQuantity(BigDecimal.ZERO);

        when(vendorRepo.findByIdAndCompany(8L, company)).thenReturn(Optional.of(vendor));
        when(locationRepo.findByIdAndCompany(100L, company)).thenReturn(Optional.of(kitchenStore));
        when(poRepo.findByIdAndCompany(77L, company)).thenReturn(Optional.of(po));
        when(materialRepo.findByIdAndCompany(33L, company)).thenReturn(Optional.of(paneer));
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, paneer)).thenReturn(Optional.of(locStock));
        when(vendorPriceRepo.findByVendorAndMaterial(vendor, paneer)).thenReturn(Optional.empty());
        when(grnRepo.save(any(InvGoodsReceipt.class))).thenAnswer(inv -> {
            InvGoodsReceipt g = inv.getArgument(0);
            if (g.getId() == null) g.setId(900L);
            return g;
        });

        // Partial receipt: 30 kg delivered, 25 kg accepted, 5 kg rejected due to spoilage
        Map<String, Object> grn1 = procurementService.receiveGoods(company, mainBranch, Map.of(
                "purchaseOrderId", 77L,
                "vendorId", 8L,
                "locationId", 100L,
                "idempotencyKey", "grn-part-1",
                "items", List.of(Map.of(
                        "materialId", 33L,
                        "receivedQty", "30",
                        "acceptedQty", "25",
                        "rejectedQty", "5",
                        "rejectionReason", "Damaged seal",
                        "unitCost", "350"
                ))
        ), "storekeeper@billipop.com");

        // Only 25 kg (= 25,000 g) accepted goods enter stock; 5 kg rejected stays out of stock
        assertEquals(0, new BigDecimal("25000.0000").compareTo(paneer.getCurrentStock()));
        assertEquals(0, new BigDecimal("25").compareTo(poItem.getReceivedQty()));
        assertEquals("PARTIALLY_RECEIVED", po.getStatus());
        assertEquals(0, new BigDecimal("8750.00").compareTo((BigDecimal) grn1.get("totalAmount")));

        // Receive remaining 25 kg -> PO transitions to RECEIVED
        procurementService.receiveGoods(company, mainBranch, Map.of(
                "purchaseOrderId", 77L,
                "vendorId", 8L,
                "locationId", 100L,
                "idempotencyKey", "grn-part-2",
                "items", List.of(Map.of(
                        "materialId", 33L,
                        "receivedQty", "25",
                        "acceptedQty", "25",
                        "rejectedQty", "0",
                        "unitCost", "350"
                ))
        ), "storekeeper@billipop.com");

        assertEquals(0, new BigDecimal("50000.0000").compareTo(paneer.getCurrentStock()));
        assertEquals("RECEIVED", po.getStatus());

        // Attempting duplicate receiving on already RECEIVED PO is blocked
        assertThrows(IllegalStateException.class, () -> procurementService.receiveGoods(company, mainBranch, Map.of(
                "purchaseOrderId", 77L,
                "vendorId", 8L,
                "locationId", 100L,
                "idempotencyKey", "grn-part-3",
                "items", List.of(Map.of("materialId", 33L, "receivedQty", "10", "acceptedQty", "10", "unitCost", "350"))
        ), "storekeeper@billipop.com"));
    }

    @Test
    void zeroStockLowStockMissingConfigAndRepeatedUpdatesConsistency() {
        InvMaterialCategory cat = new InvMaterialCategory();
        cat.setId(5L);
        cat.setCompany(company);
        cat.setName("Rice & Grains");

        InvVendor vendor = new InvVendor();
        vendor.setId(88L);
        vendor.setCompany(company);
        vendor.setName("Deccan Agro");
        vendor.setWhatsappVerified(true);
        vendor.setIsActive(true);

        // 1. Zero-stock material WITH valid reorder limit -> must produce restock suggestion & OUT_OF_STOCK alert
        InvMaterial rice = new InvMaterial();
        rice.setId(201L);
        rice.setCompany(company);
        rice.setCategory(cat);
        rice.setDefaultVendor(vendor);
        rice.setName("Basmati Rice");
        rice.setPurchaseUnit("kg");
        rice.setConsumptionUnit("g");
        rice.setConversionFactor(new BigDecimal("1000"));
        rice.setCurrentStock(BigDecimal.ZERO);
        rice.setMinimumStock(new BigDecimal("10000"));
        rice.setReorderLevel(new BigDecimal("20000"));
        rice.setTargetStock(new BigDecimal("100000"));
        rice.setPurchasePrice(new BigDecimal("95"));

        // 2. Low-stock material WITH pending PO & reserved production batch
        InvMaterial oil = new InvMaterial();
        oil.setId(202L);
        oil.setCompany(company);
        oil.setDefaultVendor(vendor);
        oil.setName("Cooking Oil");
        oil.setPurchaseUnit("litre");
        oil.setConsumptionUnit("ml");
        oil.setConversionFactor(new BigDecimal("1000"));
        oil.setCurrentStock(new BigDecimal("3000")); // 3 L
        oil.setReorderLevel(new BigDecimal("5000")); // 5 L
        oil.setTargetStock(new BigDecimal("30000")); // 30 L
        oil.setPurchasePrice(new BigDecimal("150"));

        // 3. In-stock material ABOVE reorder limit -> must NOT produce restock suggestion
        InvMaterial sugar = new InvMaterial();
        sugar.setId(203L);
        sugar.setCompany(company);
        sugar.setName("Sugar");
        sugar.setPurchaseUnit("kg");
        sugar.setConsumptionUnit("g");
        sugar.setConversionFactor(new BigDecimal("1000"));
        sugar.setCurrentStock(new BigDecimal("25000")); // 25 kg >= 10 kg
        sugar.setReorderLevel(new BigDecimal("10000"));
        sugar.setTargetStock(new BigDecimal("50000"));

        // 4. Zero-stock material WITHOUT reorder configuration -> must appear in unconfiguredRestockItems
        InvMaterial cardamom = new InvMaterial();
        cardamom.setId(204L);
        cardamom.setCompany(company);
        cardamom.setName("Cardamom");
        cardamom.setPurchaseUnit("kg");
        cardamom.setConsumptionUnit("g");
        cardamom.setConversionFactor(new BigDecimal("1000"));
        cardamom.setCurrentStock(BigDecimal.ZERO);
        cardamom.setReorderLevel(BigDecimal.ZERO);
        cardamom.setMinimumStock(BigDecimal.ZERO);
        cardamom.setTargetStock(BigDecimal.ZERO);

        InvPurchaseOrder openOilPo = new InvPurchaseOrder();
        openOilPo.setId(501L);
        openOilPo.setCompany(company);
        openOilPo.setVendor(vendor);
        openOilPo.setStatus("APPROVED");
        InvPurchaseOrderItem openOilItem = new InvPurchaseOrderItem();
        openOilItem.setPurchaseOrder(openOilPo);
        openOilItem.setMaterial(oil);
        openOilItem.setOrderedQty(new BigDecimal("10")); // 10 L = 10,000 ml on order
        openOilItem.setReceivedQty(BigDecimal.ZERO);
        openOilPo.getItems().add(openOilItem);

        InvProductionBatch plannedBatch = new InvProductionBatch();
        plannedBatch.setId(601L);
        plannedBatch.setCompany(company);
        plannedBatch.setStatus("PLANNED");
        InvProductionBatchItem reservedIng = new InvProductionBatchItem();
        reservedIng.setProductionBatch(plannedBatch);
        reservedIng.setMaterial(oil);
        reservedIng.setExpectedQty(new BigDecimal("2000")); // 2,000 ml reserved
        plannedBatch.getItems().add(reservedIng);

        List<InvAuditLog> persistedAuditLogs = new ArrayList<>();
        AtomicLong auditSeq = new AtomicLong(1);
        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(List.of(rice, oil, sugar, cardamom));
        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(openOilPo));
        when(productionRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(plannedBatch));
        when(vendorPriceRepo.findByVendorAndMaterial(eq(vendor), any())).thenReturn(Optional.empty());
        when(auditLogRepo.save(any(InvAuditLog.class))).thenAnswer(inv -> {
            InvAuditLog log = inv.getArgument(0);
            if (log.getId() == null) log.setId(auditSeq.getAndIncrement());
            persistedAuditLogs.add(0, log);
            return log;
        });
        when(auditLogRepo.findTop100ByCompanyAndModuleAndEntityIdOrderByCreatedAtDescIdDesc(
                eq(company), eq(StockThresholdMonitorService.MODULE_ALERTS), anyLong()))
                .thenAnswer(inv -> {
                    Long eid = inv.getArgument(2);
                    return persistedAuditLogs.stream().filter(l -> eid.equals(l.getEntityId())).toList();
                });

        // Repeated evaluation scans must deduplicate alert history events
        int firstScan = thresholdMonitor.evaluateAllCompanyMaterials(company, mainBranch, "MANUAL_SCAN", "owner@billipop.com");
        int secondScan = thresholdMonitor.evaluateAllCompanyMaterials(company, mainBranch, "MANUAL_SCAN", "owner@billipop.com");
        assertEquals(4, firstScan);
        assertEquals(4, secondScan);
        long riceAlertCount = persistedAuditLogs.stream()
                .filter(l -> Long.valueOf(201L).equals(l.getEntityId()) && "OUT_OF_STOCK".equals(l.getAction()))
                .count();
        assertEquals(1, riceAlertCount, "Repeated scans must not duplicate OUT_OF_STOCK alert events");

        // Summary KPIs, Restock Suggestions & Missing Config detection must stay completely consistent
        Map<String, Object> summary = controlService.getAlertsAndReportSummary(company, false);
        assertEquals(4, summary.get("totalMaterials"));
        assertEquals(2L, summary.get("outOfStockCount")); // Rice + Cardamom
        assertEquals(1L, summary.get("lowStockCount"));    // Oil
        assertEquals(1, summary.get("inStockCount"));      // Sugar
        assertEquals(1, summary.get("unconfiguredCount")); // Cardamom
        assertEquals(2, summary.get("suggestionCount"));   // Rice + Oil

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> suggestions = (List<Map<String, Object>>) summary.get("poSuggestions");
        assertEquals(2, suggestions.size());

        Map<String, Object> riceSug = suggestions.stream().filter(s -> Long.valueOf(201L).equals(s.get("materialId"))).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) riceSug.get("suggestedQty")));
        assertEquals(false, riceSug.get("isDemo"));

        // Cooking Oil: Target (30,000) - [Avail (3,000) + OnOrder (10,000) - Reserved (2,000)] = 19,000 ml -> 19 L
        Map<String, Object> oilSug = suggestions.stream().filter(s -> Long.valueOf(202L).equals(s.get("materialId"))).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("19.00").compareTo((BigDecimal) oilSug.get("suggestedQty")));
        assertEquals(true, oilSug.get("hasPendingPo"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> unconfigured = (List<Map<String, Object>>) summary.get("unconfiguredRestockItems");
        assertEquals(1, unconfigured.size());
        assertEquals("Cardamom", unconfigured.get(0).get("materialName"));
        assertEquals("REORDER_CONFIG_REQUIRED", unconfigured.get(0).get("configurationStatus"));

        // Consistency check against Material DTO
        Map<String, Object> cardamomDto = materialService.toMaterialDto(
                cardamom, List.of(), thresholdMonitor.computeAllPositions(company).get(204L), 0);
        assertEquals("REORDER_CONFIG_REQUIRED", cardamomDto.get("configurationStatus"));
        assertEquals(false, cardamomDto.get("reorderConfigured"));
        assertEquals("OUT_OF_STOCK", cardamomDto.get("stockStatus"));

        // Simulate receiving 100 kg Rice -> immediate summary update clears Rice out-of-stock & suggestion
        rice.setCurrentStock(new BigDecimal("100000"));
        rice.setAverageCost(new BigDecimal("0.095"));
        Map<String, Object> afterReceive = controlService.getAlertsAndReportSummary(company, false);
        assertEquals(1L, afterReceive.get("outOfStockCount")); // Only Cardamom remains out of stock
        assertEquals(1, afterReceive.get("suggestionCount"));  // Only Oil suggestion remains
        assertEquals(2, afterReceive.get("inStockCount"));     // Rice + Sugar
    }

    @Test
    void legacyDemoFieldsNeverPolluteOperationalSummaryAndClearCleansThemUp() {
        List<InvMaterial> mats = new ArrayList<>();
        long idSeq = 300L;
        for (String name : List.of("Basmati Rice", "Potato", "Onion", "Cooking Oil", "Paneer")) {
            InvMaterial m = new InvMaterial();
            m.setId(idSeq++);
            m.setCompany(company);
            m.setName(name);
            m.setPurchaseUnit("kg");
            m.setConsumptionUnit("g");
            m.setConversionFactor(new BigDecimal("1000"));
            m.setCurrentStock(BigDecimal.ZERO);
            m.setReorderLevel(BigDecimal.ZERO);
            m.setTargetStock(BigDecimal.ZERO);
            m.setDemoModeEnabled(true);
            m.setDemoStockQty(new BigDecimal("10000"));
            m.setDemoReorderLevel(new BigDecimal("5000"));
            m.setDemoTargetStock(new BigDecimal("25000"));
            m.setDemoUnitPrice(new BigDecimal("200"));
            m.setIsActive(true);
            mats.add(m);
        }

        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(mats);
        when(materialRepo.findByCompanyOrderByNameAsc(company)).thenReturn(mats);
        when(materialRepo.save(any(InvMaterial.class))).thenAnswer(inv -> inv.getArgument(0));

        // Summary must report pure operational reality with zero demo overlay metrics
        Map<String, Object> summary = controlService.getAlertsAndReportSummary(company, true);
        assertEquals(0, new BigDecimal("0.00").compareTo((BigDecimal) summary.get("totalStockValuation")));
        assertEquals(0, new BigDecimal("0.00").compareTo((BigDecimal) summary.get("demoStockValuation")));
        assertEquals(0, summary.get("demoMaterialsCount"));
        assertEquals(5L, summary.get("outOfStockCount"));
        assertEquals(0, summary.get("suggestionCount"));
        assertEquals(5, summary.get("unconfiguredCount"));

        Map<String, Object> cleared = materialService.clearDemoInventoryForCompany(company, mainBranch, "owner@billipop.com");
        assertEquals(5, cleared.get("clearedCount"));
        for (InvMaterial m : mats) {
            assertFalse(Boolean.TRUE.equals(m.getDemoModeEnabled()));
            assertNull(m.getDemoStockQty());
        }
    }

    @Test
    void autoPoGeneratesForBothLowAndOutOfStockWithFallbackVendorAndUnconfiguredMoq() {
        InvVendor fallbackVendor = new InvVendor();
        fallbackVendor.setId(91L);
        fallbackVendor.setCompany(company);
        fallbackVendor.setName("Metro Wholesale");
        fallbackVendor.setLeadTimeDays(2);
        fallbackVendor.setIsActive(true);

        // 1. Live LOW_STOCK material with NO defaultVendor
        InvMaterial butter = new InvMaterial();
        butter.setId(401L);
        butter.setCompany(company);
        butter.setName("Butter");
        butter.setPurchaseUnit("kg");
        butter.setConsumptionUnit("g");
        butter.setConversionFactor(new BigDecimal("1000"));
        butter.setCurrentStock(new BigDecimal("4000")); // 4 kg
        butter.setReorderLevel(new BigDecimal("5000")); // 5 kg
        butter.setTargetStock(new BigDecimal("20000")); // 20 kg -> deficit 16 kg

        // 2. Live OUT_OF_STOCK material with NO defaultVendor & configured limit
        InvMaterial chicken = new InvMaterial();
        chicken.setId(402L);
        chicken.setCompany(company);
        chicken.setName("Chicken");
        chicken.setPurchaseUnit("kg");
        chicken.setConsumptionUnit("g");
        chicken.setConversionFactor(new BigDecimal("1000"));
        chicken.setCurrentStock(BigDecimal.ZERO);
        chicken.setReorderLevel(new BigDecimal("10000")); // 10 kg
        chicken.setTargetStock(new BigDecimal("40000"));  // 40 kg -> deficit 40 kg

        // 3. Unconfigured OUT_OF_STOCK material (even if legacy demo fields existed, ignores demo and orders MOQ only when opted in)
        InvMaterial cardamom = new InvMaterial();
        cardamom.setId(404L);
        cardamom.setCompany(company);
        cardamom.setName("Cardamom");
        cardamom.setPurchaseUnit("kg");
        cardamom.setConsumptionUnit("g");
        cardamom.setConversionFactor(new BigDecimal("1000"));
        cardamom.setCurrentStock(BigDecimal.ZERO);
        cardamom.setReorderLevel(BigDecimal.ZERO);
        cardamom.setTargetStock(BigDecimal.ZERO);
        cardamom.setMinOrderQty(new BigDecimal("2"));
        cardamom.setDemoModeEnabled(true);
        cardamom.setDemoStockQty(new BigDecimal("1000"));

        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company))
                .thenReturn(List.of(butter, chicken, cardamom));
        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of());
        when(productionRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of());

        // Case A: When 0 active vendors exist, must throw actionable IllegalStateException
        when(vendorRepo.findByCompanyOrderByNameAsc(company)).thenReturn(List.of());
        when(vendorPriceRepo.findByCompany(company)).thenReturn(List.of());
        IllegalStateException noVendorEx = assertThrows(IllegalStateException.class, () ->
                procurementService.createAutoPurchaseOrders(company, mainBranch, "owner@billipop.com"));
        assertTrue(noVendorEx.getMessage().contains("no active Vendor"));

        // Case B: Active vendor -> BOTH Low Stock & configured Out of Stock resolve automatically
        when(vendorRepo.findByCompanyOrderByNameAsc(company)).thenReturn(List.of(fallbackVendor));
        when(vendorRepo.findByIdAndCompany(91L, company)).thenReturn(Optional.of(fallbackVendor));
        when(materialRepo.findByIdAndCompany(401L, company)).thenReturn(Optional.of(butter));
        when(materialRepo.findByIdAndCompany(402L, company)).thenReturn(Optional.of(chicken));
        when(materialRepo.findByIdAndCompany(404L, company)).thenReturn(Optional.of(cardamom));
        AtomicLong poIdSeq = new AtomicLong(800L);
        when(poRepo.save(any(InvPurchaseOrder.class))).thenAnswer(inv -> {
            InvPurchaseOrder p = inv.getArgument(0);
            if (p.getId() == null) p.setId(poIdSeq.getAndIncrement());
            return p;
        });

        List<Map<String, Object>> livePos = procurementService.createAutoPurchaseOrders(
                company, mainBranch, "owner@billipop.com");
        assertEquals(1, livePos.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> liveItems = (List<Map<String, Object>>) livePos.get(0).get("items");
        assertEquals(2, liveItems.size()); // Butter (16 kg) + Chicken (40 kg)

        // Case C: With includeUnconfiguredOutOfStock=true, Cardamom (MOQ 2 kg) is also included cleanly without demo data
        List<Map<String, Object>> fullPos = procurementService.createAutoPurchaseOrders(
                company, mainBranch, "owner@billipop.com", "PENDING_APPROVAL", 91L, false, true, null);
        assertEquals(1, fullPos.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> allItems = (List<Map<String, Object>>) fullPos.get(0).get("items");
        assertEquals(3, allItems.size());
        assertEquals(0, BigDecimal.ZERO.compareTo(chicken.getCurrentStock()));
        verify(movementRepo, never()).save(any());
    }
}
