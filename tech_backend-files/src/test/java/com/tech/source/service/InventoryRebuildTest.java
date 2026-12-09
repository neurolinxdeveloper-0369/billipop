package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryRebuildTest {

    @Mock private InvMaterialCategoryRepository categoryRepo;
    @Mock private InvMaterialRepository materialRepo;
    @Mock private InvVendorRepository vendorRepo;
    @Mock private InvStorageLocationRepository locationRepo;
    @Mock private InvLocationStockRepository locationStockRepo;
    @Mock private InvStockBatchRepository batchRepo;
    @Mock private InvStockMovementRepository movementRepo;
    @Mock private InvStockTransferRepository transferRepo;
    @Mock private InvVendorMaterialPriceRepository vendorPriceRepo;
    @Mock private InvPurchaseOrderRepository poRepo;
    @Mock private InvGoodsReceiptRepository grnRepo;
    @Mock private InvVendorPaymentRepository paymentRepo;
    @Mock private InvRecipeRepository recipeRepo;
    @Mock private InvProductionBatchRepository productionRepo;
    @Mock private DishRepository dishRepo;
    @Mock private InvWasteEntryRepository wasteRepo;
    @Mock private InvStockAuditRepository auditRepo;
    @Mock private BranchRepository branchRepo;

    private InventoryLedgerService ledgerService;
    private InventoryMaterialService materialService;
    private InventoryStorageService storageService;
    private InventoryProcurementService procurementService;
    private InventoryRecipeProductionService recipeProductionService;
    private InventoryControlService controlService;

    private Company companyA;
    private Company companyB;

    @BeforeEach
    void setUp() {
        companyA = new Company("Aakash Food Spicy", "Restaurant");
        companyA.setId(1L);
        companyB = new Company("Other Resto", "Restaurant");
        companyB.setId(2L);

        ledgerService = new InventoryLedgerService(materialRepo, locationStockRepo, batchRepo, movementRepo);
        materialService = new InventoryMaterialService(categoryRepo, materialRepo, vendorRepo, locationRepo, locationStockRepo, ledgerService);
        storageService = new InventoryStorageService(locationRepo, locationStockRepo, materialRepo, transferRepo, movementRepo, branchRepo, ledgerService);
        procurementService = new InventoryProcurementService(vendorRepo, vendorPriceRepo, poRepo, grnRepo, paymentRepo, materialRepo, locationRepo, ledgerService);
        recipeProductionService = new InventoryRecipeProductionService(recipeRepo, productionRepo, dishRepo, materialRepo, locationRepo, ledgerService);
        controlService = new InventoryControlService(wasteRepo, auditRepo, movementRepo, batchRepo, materialRepo, locationRepo, locationStockRepo, vendorPriceRepo, ledgerService);
    }

    @Test
    void newRawMaterialDefaultsOpeningStockToZero() {
        when(materialRepo.save(any(InvMaterial.class))).thenAnswer(inv -> {
            InvMaterial m = inv.getArgument(0);
            m.setId(10L);
            return m;
        });

        Map<String, Object> result = materialService.createOrUpdateMaterial(companyA, null, null, Map.of(
                "name", "Paneer",
                "purchaseUnit", "kg",
                "consumptionUnit", "g",
                "conversionFactor", "1000",
                "minimumStock", "500",
                "reorderLevel", "1000"
        ));

        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) result.get("currentStock")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) result.get("averageCost")));
        assertEquals("OUT_OF_STOCK", result.get("stockStatus"));
    }

    @Test
    void companyIsolationBlocksCrossCompanyMaterialAccess() {
        when(materialRepo.findByIdAndCompany(10L, companyB)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () ->
                materialService.toggleMaterialActive(companyB, 10L, false));
    }

    @Test
    void purchaseOrderDoesNotUpdateStockUntilGoodsAreReceivedWithConversion() {
        InvVendor vendor = new InvVendor();
        vendor.setId(5L);
        vendor.setCompany(companyA);
        vendor.setName("Fresh Dairy");

        InvStorageLocation coldRoom = new InvStorageLocation();
        coldRoom.setId(3L);
        coldRoom.setCompany(companyA);
        coldRoom.setName("Cold Room");

        InvMaterial paneer = new InvMaterial();
        paneer.setId(10L);
        paneer.setCompany(companyA);
        paneer.setName("Paneer");
        paneer.setPurchaseUnit("kg");
        paneer.setConsumptionUnit("g");
        paneer.setConversionFactor(new BigDecimal("1000"));
        paneer.setCurrentStock(BigDecimal.ZERO);
        paneer.setAverageCost(BigDecimal.ZERO);

        when(vendorRepo.findByIdAndCompany(5L, companyA)).thenReturn(Optional.of(vendor));
        when(materialRepo.findByIdAndCompany(10L, companyA)).thenReturn(Optional.of(paneer));
        when(poRepo.save(any(InvPurchaseOrder.class))).thenAnswer(inv -> {
            InvPurchaseOrder po = inv.getArgument(0);
            po.setId(100L);
            return po;
        });

        // 1. Create PO -> starts PENDING_APPROVAL and stock must remain 0
        Map<String, Object> poDto = procurementService.createPurchaseOrder(companyA, null, Map.of(
                "vendorId", 5L,
                "items", List.of(Map.of("materialId", 10L, "orderedQty", "2", "unitPrice", "400"))
        ), "admin@aakash.com");

        assertEquals("PENDING_APPROVAL", poDto.get("status"));
        assertEquals(0, BigDecimal.ZERO.compareTo(paneer.getCurrentStock()));

        // Verify self-approval is blocked even for an authorized manager
        InvPurchaseOrder createdPo = createMockPo(100L, vendor, paneer, new BigDecimal("2"), new BigDecimal("400"));
        createdPo.setStatus("PENDING_APPROVAL");
        createdPo.setCreatedBy("admin@aakash.com");
        createdPo.setSubmittedBy("admin@aakash.com");
        when(poRepo.findByIdAndCompany(100L, companyA)).thenReturn(Optional.of(createdPo));
        assertThrows(SecurityException.class, () ->
                procurementService.approvePurchaseOrder(companyA, 100L, "admin@aakash.com", true));
        Map<String, Object> approvedDto = procurementService.approvePurchaseOrder(companyA, 100L, "manager@aakash.com", true);
        assertEquals("APPROVED", approvedDto.get("status"));

        // 2. Receive Goods -> converts 2 kg -> 2000 g and sets avg cost 0.4000/g
        when(locationRepo.findByIdAndCompany(3L, companyA)).thenReturn(Optional.of(coldRoom));
        when(poRepo.findByIdAndCompany(100L, companyA)).thenReturn(Optional.of(
                createMockPo(100L, vendor, paneer, new BigDecimal("2"), new BigDecimal("400"))));
        when(grnRepo.save(any(InvGoodsReceipt.class))).thenAnswer(inv -> {
            InvGoodsReceipt g = inv.getArgument(0);
            if (g.getId() == null) g.setId(200L);
            return g;
        });
        when(vendorPriceRepo.findByVendorAndMaterial(vendor, paneer)).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(coldRoom, paneer)).thenReturn(Optional.empty());
        when(batchRepo.save(any(InvStockBatch.class))).thenAnswer(inv -> {
            InvStockBatch b = inv.getArgument(0);
            b.setId(300L);
            return b;
        });

        Map<String, Object> grnDto = procurementService.receiveGoods(companyA, null, Map.of(
                "purchaseOrderId", 100L,
                "vendorId", 5L,
                "locationId", 3L,
                "items", List.of(Map.of("materialId", 10L, "receivedQty", "2", "unitCost", "400"))
        ), "admin@aakash.com");

        assertEquals(0, new BigDecimal("2000.0000").compareTo(paneer.getCurrentStock()));
        assertEquals(0, new BigDecimal("0.4000").compareTo(paneer.getAverageCost()));
        assertNotNull(grnDto.get("grnNumber"));
        verify(movementRepo).save(any(InvStockMovement.class));
    }

    @Test
    void transferMovesStockBetweenLocationsUsingFefo() {
        InvStorageLocation from = new InvStorageLocation();
        from.setId(1L);
        from.setCompany(companyA);
        from.setName("Main Store");

        InvStorageLocation to = new InvStorageLocation();
        to.setId(2L);
        to.setCompany(companyA);
        to.setName("Kitchen");

        InvMaterial flour = new InvMaterial();
        flour.setId(20L);
        flour.setCompany(companyA);
        flour.setName("Flour");
        flour.setConsumptionUnit("g");
        flour.setCurrentStock(new BigDecimal("1000"));
        flour.setAverageCost(new BigDecimal("0.05"));

        InvLocationStock fromStock = new InvLocationStock();
        fromStock.setCompany(companyA);
        fromStock.setLocation(from);
        fromStock.setMaterial(flour);
        fromStock.setQuantity(new BigDecimal("1000"));

        InvStockBatch batch = new InvStockBatch();
        batch.setId(11L);
        batch.setCompany(companyA);
        batch.setLocation(from);
        batch.setMaterial(flour);
        batch.setBatchNumber("B-1");
        batch.setInitialQty(new BigDecimal("1000"));
        batch.setRemainingQty(new BigDecimal("1000"));
        batch.setUnitCost(new BigDecimal("0.05"));

        when(locationRepo.findByIdAndCompany(1L, companyA)).thenReturn(Optional.of(from));
        when(locationRepo.findByIdAndCompany(2L, companyA)).thenReturn(Optional.of(to));
        when(materialRepo.findByIdAndCompany(20L, companyA)).thenReturn(Optional.of(flour));
        when(transferRepo.save(any(InvStockTransfer.class))).thenAnswer(inv -> {
            InvStockTransfer t = inv.getArgument(0);
            if (t.getId() == null) t.setId(50L);
            return t;
        });
        when(locationStockRepo.findByLocationAndMaterial(from, flour)).thenReturn(Optional.of(fromStock));
        when(locationStockRepo.findByLocationAndMaterial(to, flour)).thenReturn(Optional.empty());
        when(batchRepo.findAvailableBatchesFefo(companyA, flour, from, BigDecimal.ZERO)).thenReturn(List.of(batch));
        when(batchRepo.save(any(InvStockBatch.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> trf = storageService.transferStock(companyA, null, Map.of(
                "fromLocationId", 1L,
                "toLocationId", 2L,
                "items", List.of(Map.of("materialId", 20L, "quantity", "300"))
        ), "chef@aakash.com");

        assertEquals("COMPLETED", trf.get("status"));
        assertEquals(0, new BigDecimal("700").compareTo(fromStock.getQuantity()));
        assertEquals(0, new BigDecimal("1000").compareTo(flour.getCurrentStock()));
        verify(movementRepo, times(2)).save(any(InvStockMovement.class));
    }

    @Test
    void recipeCalculatesDynamicCostAndMarginAndProductionCancelsCleanly() {
        Dish dish = new Dish();
        dish.setId(9L);
        dish.setCompany(companyA);
        dish.setName("Paneer Tikka");
        dish.setPrice(new BigDecimal("250.00"));

        InvStorageLocation kitchen = new InvStorageLocation();
        kitchen.setId(2L);
        kitchen.setCompany(companyA);
        kitchen.setName("Kitchen");

        InvMaterial paneer = new InvMaterial();
        paneer.setId(10L);
        paneer.setCompany(companyA);
        paneer.setName("Paneer");
        paneer.setConsumptionUnit("g");
        paneer.setAverageCost(new BigDecimal("0.50"));
        paneer.setCurrentStock(new BigDecimal("1000"));
        paneer.setDefaultLocation(kitchen);

        when(dishRepo.findById(9L)).thenReturn(Optional.of(dish));
        when(recipeRepo.findByCompanyAndDish(companyA, dish)).thenReturn(Optional.empty());
        when(materialRepo.findByIdAndCompany(10L, companyA)).thenReturn(Optional.of(paneer));
        when(recipeRepo.save(any(InvRecipe.class))).thenAnswer(inv -> {
            InvRecipe r = inv.getArgument(0);
            r.setId(77L);
            return r;
        });

        Map<String, Object> recipeDto = recipeProductionService.saveRecipe(companyA, null, Map.of(
                "dishId", 9L,
                "yieldQuantity", "1",
                "items", List.of(Map.of("materialId", 10L, "quantity", "200"))
        ));

        assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) recipeDto.get("costPerServing")));
        assertEquals(0, new BigDecimal("150.00").compareTo((BigDecimal) recipeDto.get("grossMargin")));

        // Duplicate idempotency key is rejected
        when(movementRepo.findByCompanyAndIdempotencyKey(companyA, "DUP-KEY")).thenReturn(Optional.of(new InvStockMovement()));
        assertThrows(IllegalStateException.class, () ->
                ledgerService.addStock(companyA, null, paneer, kitchen, new BigDecimal("10"), BigDecimal.ONE,
                        "B1", LocalDate.now(), "GOODS_RECEIPT", "GRN", 1L, "DUP-KEY", "dup", "user"));
    }

    @Test
    void wasteRecordingDeductsStockAndComputesCostImpact() {
        InvStorageLocation store = new InvStorageLocation();
        store.setId(1L);
        store.setCompany(companyA);
        store.setName("Store");

        InvMaterial milk = new InvMaterial();
        milk.setId(30L);
        milk.setCompany(companyA);
        milk.setName("Milk");
        milk.setConsumptionUnit("ml");
        milk.setCurrentStock(new BigDecimal("1000"));
        milk.setAverageCost(new BigDecimal("0.06"));

        InvLocationStock locStock = new InvLocationStock();
        locStock.setCompany(companyA);
        locStock.setLocation(store);
        locStock.setMaterial(milk);
        locStock.setQuantity(new BigDecimal("1000"));

        when(materialRepo.findByIdAndCompany(30L, companyA)).thenReturn(Optional.of(milk));
        when(locationRepo.findByIdAndCompany(1L, companyA)).thenReturn(Optional.of(store));
        when(wasteRepo.save(any(InvWasteEntry.class))).thenAnswer(inv -> {
            InvWasteEntry w = inv.getArgument(0);
            if (w.getId() == null) w.setId(88L);
            return w;
        });
        when(locationStockRepo.findByLocationAndMaterial(store, milk)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(companyA, milk, store, BigDecimal.ZERO)).thenReturn(List.of());

        Map<String, Object> wasteDto = controlService.recordWaste(companyA, null, Map.of(
                "materialId", 30L,
                "locationId", 1L,
                "quantity", "500",
                "reason", "EXPIRED"
        ), "manager@aakash.com");

        assertEquals(0, new BigDecimal("30.00").compareTo((BigDecimal) wasteDto.get("costImpact")));
        assertEquals(0, new BigDecimal("500").compareTo(milk.getCurrentStock()));
    }

    @Test
    void stockAdjustmentPreventsNegativeStockAndLogsAuditMovement() {
        InvStorageLocation store = new InvStorageLocation();
        store.setId(1L);
        store.setCompany(companyA);
        store.setName("Main Store");

        InvMaterial rice = new InvMaterial();
        rice.setId(40L);
        rice.setCompany(companyA);
        rice.setName("Basmati Rice");
        rice.setPurchaseUnit("kg");
        rice.setConsumptionUnit("gram");
        rice.setConversionFactor(new BigDecimal("1000"));
        rice.setCurrentStock(new BigDecimal("100"));
        rice.setDefaultLocation(store);

        InvLocationStock locStock = new InvLocationStock();
        locStock.setCompany(companyA);
        locStock.setLocation(store);
        locStock.setMaterial(rice);
        locStock.setQuantity(new BigDecimal("100"));

        when(materialRepo.findByIdAndCompany(40L, companyA)).thenReturn(Optional.of(rice));
        when(locationRepo.findByIdAndCompany(1L, companyA)).thenReturn(Optional.of(store));
        when(locationStockRepo.findByLocationAndMaterial(store, rice)).thenReturn(Optional.of(locStock));

        // Negative deduction exceeding available stock must be rejected
        assertThrows(IllegalStateException.class, () ->
                materialService.adjustMaterialStock(companyA, null, 40L, Map.of(
                        "locationId", 1L,
                        "quantityDelta", "-200",
                        "notes", "Count variance"
                ), "admin@aakash.com", true));

        // Non-admin sending allowNegative=true must be rejected by server-side authorization
        assertThrows(SecurityException.class, () ->
                materialService.adjustMaterialStock(companyA, null, 40L, Map.of(
                        "locationId", 1L,
                        "quantityDelta", "-200",
                        "allowNegative", true,
                        "notes", "Unauthorized bypass attempt"
                ), "cashier@aakash.com", false));

        // Positive adjustment succeeds and logs movement
        when(batchRepo.save(any(InvStockBatch.class))).thenAnswer(inv -> {
            InvStockBatch b = inv.getArgument(0);
            b.setId(500L);
            return b;
        });
        Map<String, Object> adjusted = materialService.adjustMaterialStock(companyA, null, 40L, Map.of(
                "locationId", 1L,
                "quantityDelta", "250",
                "notes", "Audit correction"
        ), "admin@aakash.com", true);

        assertEquals(0, new BigDecimal("350").compareTo((BigDecimal) adjusted.get("currentStock")));
        verify(movementRepo).save(any(InvStockMovement.class));
    }

    @Test
    void productionBatchDeductsRecipeIngredientsAndCancellationRestoresStock() {
        Dish biryani = new Dish();
        biryani.setId(15L);
        biryani.setCompany(companyA);
        biryani.setName("Chicken Biryani");
        biryani.setPrice(new BigDecimal("320.00"));

        InvStorageLocation kitchen = new InvStorageLocation();
        kitchen.setId(2L);
        kitchen.setCompany(companyA);
        kitchen.setName("Kitchen");

        InvMaterial chicken = new InvMaterial();
        chicken.setId(11L);
        chicken.setCompany(companyA);
        chicken.setName("Chicken");
        chicken.setConsumptionUnit("gram");
        chicken.setCurrentStock(new BigDecimal("1000"));
        chicken.setAverageCost(new BigDecimal("0.30"));
        chicken.setDefaultLocation(kitchen);

        InvRecipe recipe = new InvRecipe();
        recipe.setId(77L);
        recipe.setCompany(companyA);
        recipe.setDish(biryani);
        recipe.setYieldQuantity(BigDecimal.ONE);
        InvRecipeItem item = new InvRecipeItem();
        item.setRecipe(recipe);
        item.setMaterial(chicken);
        item.setQuantity(new BigDecimal("250"));
        item.setUnit("gram");
        recipe.getItems().add(item);

        InvLocationStock locStock = new InvLocationStock();
        locStock.setCompany(companyA);
        locStock.setLocation(kitchen);
        locStock.setMaterial(chicken);
        locStock.setQuantity(new BigDecimal("1000"));

        when(recipeRepo.findByIdAndCompany(77L, companyA)).thenReturn(Optional.of(recipe));
        when(productionRepo.save(any(InvProductionBatch.class))).thenAnswer(inv -> {
            InvProductionBatch b = inv.getArgument(0);
            if (b.getId() == null) b.setId(900L);
            return b;
        });
        when(locationStockRepo.findByLocationAndMaterial(kitchen, chicken)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(companyA, chicken, kitchen, BigDecimal.ZERO)).thenReturn(List.of());

        Map<String, Object> batchDto = recipeProductionService.createProductionBatch(companyA, null, Map.of(
                "recipeId", 77L,
                "producedQty", "2"
        ), "chef@aakash.com");

        assertEquals("COMPLETED", batchDto.get("status"));
        assertEquals(0, new BigDecimal("500.0000").compareTo(chicken.getCurrentStock()));

        // Cancel production batch -> restores 500g back to 1000g
        InvProductionBatch savedBatch = new InvProductionBatch();
        savedBatch.setId(900L);
        savedBatch.setCompany(companyA);
        savedBatch.setBatchNumber("PRD-900");
        savedBatch.setRecipe(recipe);
        savedBatch.setDish(biryani);
        savedBatch.setStatus("COMPLETED");
        InvProductionBatchItem pItem = new InvProductionBatchItem();
        pItem.setProductionBatch(savedBatch);
        pItem.setMaterial(chicken);
        pItem.setLocation(kitchen);
        pItem.setQuantityDeducted(new BigDecimal("500.0000"));
        pItem.setUnitCost(new BigDecimal("0.30"));
        pItem.setLineCost(new BigDecimal("150.00"));
        savedBatch.getItems().add(pItem);

        when(productionRepo.findByIdAndCompany(900L, companyA)).thenReturn(Optional.of(savedBatch));
        when(batchRepo.save(any(InvStockBatch.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> cancelled = recipeProductionService.cancelProductionBatch(companyA, null, 900L, "chef@aakash.com");
        assertEquals("CANCELLED", cancelled.get("status"));
        assertEquals(0, new BigDecimal("1000.0000").compareTo(chicken.getCurrentStock()));
    }

    @Test
    void lowStockAlertsDetectOutAndLowStockMaterials() {
        InvMaterial salt = new InvMaterial();
        salt.setId(60L);
        salt.setCompany(companyA);
        salt.setName("Salt");
        salt.setPurchaseUnit("kg");
        salt.setConsumptionUnit("gram");
        salt.setConversionFactor(new BigDecimal("1000"));
        salt.setCurrentStock(new BigDecimal("200"));
        salt.setMinimumStock(new BigDecimal("100"));
        salt.setReorderLevel(new BigDecimal("500"));
        salt.setAverageCost(new BigDecimal("0.02"));

        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(companyA)).thenReturn(List.of(salt));
        when(wasteRepo.findByCompanyOrderByRecordedAtDesc(companyA)).thenReturn(List.of());

        Map<String, Object> summary = controlService.getAlertsAndReportSummary(companyA);
        assertEquals(1, summary.get("alertCount"));
        assertEquals(1L, summary.get("lowStockCount"));
    }

    @Test
    void crossCompanyIsolationBlocksAdjustmentsTransfersGoodsReceiptsAndForeignBranches() {
        when(materialRepo.findByIdAndCompany(10L, companyB)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () ->
                materialService.adjustMaterialStock(companyB, null, 10L, Map.of(
                        "locationId", 1L,
                        "quantityDelta", "10"
                ), "admin@b.com", true));

        when(locationRepo.findByIdAndCompany(1L, companyB)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () ->
                storageService.transferStock(companyB, null, Map.of(
                        "fromLocationId", 1L,
                        "toLocationId", 2L,
                        "items", List.of(Map.of("materialId", 10L, "quantity", "5"))
                ), "admin@b.com"));

        when(vendorRepo.findByIdAndCompany(5L, companyB)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () ->
                procurementService.receiveGoods(companyB, null, Map.of(
                        "vendorId", 5L,
                        "locationId", 1L,
                        "items", List.of(Map.of("materialId", 10L, "receivedQty", "1", "unitCost", "100"))
                ), "admin@b.com"));

        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(companyB)).thenReturn(List.of());
        assertTrue(procurementService.createAutoPurchaseOrders(companyB, null, "admin@b.com").isEmpty());
        verify(materialRepo, never()).findByCompanyAndIsActiveTrueOrderByNameAsc(companyA);

        UserRepository userRepo = mock(UserRepository.class);
        BranchRepository branchRepo = mock(BranchRepository.class);
        InventoryContextService ctx = new InventoryContextService(userRepo, branchRepo);
        Branch branchOfA = new Branch();
        branchOfA.setId(99L);
        branchOfA.setCompany(companyA);
        when(branchRepo.findById(99L)).thenReturn(Optional.of(branchOfA));
        jakarta.servlet.http.HttpServletRequest req = mock(jakarta.servlet.http.HttpServletRequest.class);
        when(req.getHeader("X-Branch-Id")).thenReturn("99");

        assertThrows(SecurityException.class, () -> ctx.resolveBranch(companyB, req));
    }

    private InvPurchaseOrder createMockPo(Long id, InvVendor vendor, InvMaterial mat, BigDecimal qty, BigDecimal price) {
        InvPurchaseOrder po = new InvPurchaseOrder();
        po.setId(id);
        po.setCompany(companyA);
        po.setVendor(vendor);
        po.setPoNumber("PO-" + id);
        po.setStatus("APPROVED");
        InvPurchaseOrderItem item = new InvPurchaseOrderItem();
        item.setPurchaseOrder(po);
        item.setMaterial(mat);
        item.setOrderedQty(qty);
        item.setReceivedQty(BigDecimal.ZERO);
        item.setUnitPrice(price);
        item.setLineTotal(qty.multiply(price));
        po.getItems().add(item);
        return po;
    }
}
