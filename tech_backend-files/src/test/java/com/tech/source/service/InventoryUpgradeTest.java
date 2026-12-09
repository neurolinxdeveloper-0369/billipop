package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLSession;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryUpgradeTest {

    @Mock private InvRecipeRepository recipeRepo;
    @Mock private InvRecipeVersionRepository recipeVersionRepo;
    @Mock private InvProductionBatchRepository productionRepo;
    @Mock private InvDishStockRepository dishStockRepo;
    @Mock private InvProductionVarianceRepository varianceRepo;
    @Mock private DishRepository dishRepo;
    @Mock private InvMaterialRepository materialRepo;
    @Mock private InvStorageLocationRepository locationRepo;
    @Mock private InvLocationStockRepository locationStockRepo;
    @Mock private InvStockBatchRepository batchRepo;
    @Mock private InvStockMovementRepository movementRepo;
    @Mock private InvVendorRepository vendorRepo;
    @Mock private InvVendorMaterialPriceRepository vendorPriceRepo;
    @Mock private InvPurchaseOrderRepository poRepo;
    @Mock private InvPoHistoryRepository poHistoryRepo;
    @Mock private InvGoodsReceiptRepository grnRepo;
    @Mock private InvVendorPaymentRepository paymentRepo;
    @Mock private InvVendorInvoiceRepository invoiceRepo;
    @Mock private InvWhatsappLogRepository whatsappLogRepo;
    @Mock private InvWasteEntryRepository wasteRepo;
    @Mock private InvStockAuditRepository stockAuditRepo;
    @Mock private InvAuditLogRepository auditLogRepo;
    @Mock private CustomerOrderRepository orderRepo;
    @Mock private BranchRepository branchRepo;
    @Mock private UserRepository userRepo;
    @Mock private RolePrivilegeRepository rolePrivilegeRepo;

    private InventoryAuditService auditService;
    private InventoryLedgerService ledgerService;
    private InventoryRecipeProductionService recipeProductionService;
    private InventoryProcurementService procurementService;
    private InventoryControlService controlService;
    private WhatsAppNotificationService whatsAppService;
    private InvoiceOcrService invoiceOcrService;
    private InventoryContextService contextService;

    private Company company;
    private Branch mainBranch;
    private Branch secondaryBranch;
    private InvStorageLocation kitchenStore;

    @TempDir
    Path tempInvoiceDir;

    @BeforeEach
    void setUp() {
        company = new Company("Billipop Kitchen", "Restaurant");
        company.setId(1L);

        mainBranch = new Branch();
        mainBranch.setId(10L);
        mainBranch.setName("Main Branch");
        mainBranch.setCompany(company);

        secondaryBranch = new Branch();
        secondaryBranch.setId(20L);
        secondaryBranch.setName("Airport Branch");
        secondaryBranch.setCompany(company);

        kitchenStore = new InvStorageLocation();
        kitchenStore.setId(100L);
        kitchenStore.setCompany(company);
        kitchenStore.setBranch(mainBranch);
        kitchenStore.setName("Kitchen Cold Store");

        auditService = new InventoryAuditService(auditLogRepo);
        ledgerService = new InventoryLedgerService(materialRepo, locationStockRepo, batchRepo, movementRepo);

        recipeProductionService = new InventoryRecipeProductionService(
                recipeRepo, productionRepo, dishRepo, materialRepo, locationRepo, ledgerService);
        ReflectionTestUtils.setField(recipeProductionService, "movementRepository", movementRepo);
        ReflectionTestUtils.setField(recipeProductionService, "recipeVersionRepository", recipeVersionRepo);
        ReflectionTestUtils.setField(recipeProductionService, "dishStockRepository", dishStockRepo);
        ReflectionTestUtils.setField(recipeProductionService, "varianceRepository", varianceRepo);
        ReflectionTestUtils.setField(recipeProductionService, "auditService", auditService);

        procurementService = new InventoryProcurementService(
                vendorRepo, vendorPriceRepo, poRepo, grnRepo, paymentRepo, materialRepo, locationRepo, ledgerService);
        ReflectionTestUtils.setField(procurementService, "poHistoryRepository", poHistoryRepo);
        ReflectionTestUtils.setField(procurementService, "productionRepository", productionRepo);
        ReflectionTestUtils.setField(procurementService, "invoiceRepository", invoiceRepo);
        ReflectionTestUtils.setField(procurementService, "auditService", auditService);

        controlService = new InventoryControlService(
                wasteRepo, stockAuditRepo, movementRepo, batchRepo, materialRepo,
                locationRepo, locationStockRepo, vendorPriceRepo, ledgerService);
        ReflectionTestUtils.setField(controlService, "varianceRepository", varianceRepo);
        ReflectionTestUtils.setField(controlService, "poRepository", poRepo);
        ReflectionTestUtils.setField(controlService, "grnRepository", grnRepo);
        ReflectionTestUtils.setField(controlService, "invoiceRepository", invoiceRepo);
        ReflectionTestUtils.setField(controlService, "productionRepository", productionRepo);
        ReflectionTestUtils.setField(controlService, "recipeRepository", recipeRepo);
        ReflectionTestUtils.setField(controlService, "orderRepository", orderRepo);
        ReflectionTestUtils.setField(controlService, "branchRepository", branchRepo);
        ReflectionTestUtils.setField(controlService, "auditService", auditService);

        whatsAppService = new WhatsAppNotificationService(whatsappLogRepo, poRepo);
        ReflectionTestUtils.setField(whatsAppService, "poHistoryRepository", poHistoryRepo);
        ReflectionTestUtils.setField(whatsAppService, "auditService", auditService);

        invoiceOcrService = new InvoiceOcrService(invoiceRepo, vendorRepo, poRepo, materialRepo);
        ReflectionTestUtils.setField(invoiceOcrService, "auditService", auditService);
        invoiceOcrService.setUploadDir(tempInvoiceDir.toString());

        contextService = new InventoryContextService(userRepo, branchRepo);
        ReflectionTestUtils.setField(contextService, "rolePrivilegeRepository", rolePrivilegeRepo);
    }

    @Test
    void recipeScaling1kg10kg20kgWithPrepLossConversionsVersioningAndZeroStockDeduction() {
        Dish biryani = dish(1L, "Chicken Biryani", "280");
        InvMaterial rice = material(11L, "Basmati Rice", "kg", "g", "1000", "50000", "0.08", kitchenStore);
        InvMaterial oil = material(12L, "Cooking Oil", "litre", "ml", "1000", "10000", "0.15", kitchenStore);

        when(dishRepo.findById(1L)).thenReturn(Optional.of(biryani));
        when(materialRepo.findByIdAndCompany(11L, company)).thenReturn(Optional.of(rice));
        when(materialRepo.findByIdAndCompany(12L, company)).thenReturn(Optional.of(oil));
        when(recipeRepo.findByCompanyAndDish(company, biryani)).thenReturn(Optional.empty());
        when(recipeRepo.save(any(InvRecipe.class))).thenAnswer(inv -> {
            InvRecipe r = inv.getArgument(0);
            r.setId(50L);
            return r;
        });

        Map<String, Object> saved = recipeProductionService.saveRecipe(company, mainBranch, Map.of(
                "dishId", 1L,
                "yieldQuantity", "1",
                "yieldUnit", "kg",
                "consumptionMode", "BATCH_PRODUCTION",
                "items", List.of(
                        Map.of("materialId", 11L, "quantity", "0.35", "unit", "kg", "prepLossPercent", "10"),
                        Map.of("materialId", 12L, "quantity", "0.05", "unit", "litre", "prepLossPercent", "0")
                )
        ), "chef@billipop.com");

        assertEquals("kg", saved.get("yieldUnit"));
        assertEquals("BATCH_PRODUCTION", saved.get("consumptionMode"));
        assertEquals(1, saved.get("currentVersion"));
        // Zero stock deducted on recipe creation/editing
        assertEquals(0, new BigDecimal("50000").compareTo(rice.getCurrentStock()));
        assertEquals(0, new BigDecimal("10000").compareTo(oil.getCurrentStock()));
        verify(batchRepo, never()).save(any());
        verify(recipeVersionRepo).save(any(InvRecipeVersion.class));

        InvRecipe storedRecipe = new InvRecipe();
        storedRecipe.setId(50L);
        storedRecipe.setCompany(company);
        storedRecipe.setDish(biryani);
        storedRecipe.setYieldQuantity(BigDecimal.ONE);
        storedRecipe.setYieldUnit("kg");
        storedRecipe.setConsumptionMode("BATCH_PRODUCTION");
        InvRecipeItem riRice = new InvRecipeItem();
        riRice.setMaterial(rice);
        riRice.setQuantity(new BigDecimal("0.35"));
        riRice.setUnit("kg");
        riRice.setPrepLossPercent(new BigDecimal("10"));
        InvRecipeItem riOil = new InvRecipeItem();
        riOil.setMaterial(oil);
        riOil.setQuantity(new BigDecimal("0.05"));
        riOil.setUnit("litre");
        riOil.setPrepLossPercent(BigDecimal.ZERO);
        storedRecipe.getItems().addAll(List.of(riRice, riOil));

        when(recipeRepo.findByIdAndCompany(50L, company)).thenReturn(Optional.of(storedRecipe));

        // 1 kg: Rice = 0.35 * 1.10 * 1000 = 385.0000 g, Oil = 50.0000 ml
        Map<String, Object> scale1 = recipeProductionService.scaleRecipe(company, 50L, new BigDecimal("1"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items1 = (List<Map<String, Object>>) scale1.get("items");
        assertEquals(0, new BigDecimal("385.0000").compareTo((BigDecimal) items1.get(0).get("requiredConsumptionQty")));
        assertEquals(0, new BigDecimal("50.0000").compareTo((BigDecimal) items1.get(1).get("requiredConsumptionQty")));
        assertTrue((Boolean) scale1.get("allIngredientsSufficient"));

        // 10 kg: Rice = 3850.0000 g, Oil = 500.0000 ml
        Map<String, Object> scale10 = recipeProductionService.scaleRecipe(company, 50L, new BigDecimal("10"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items10 = (List<Map<String, Object>>) scale10.get("items");
        assertEquals(0, new BigDecimal("3850.0000").compareTo((BigDecimal) items10.get(0).get("requiredConsumptionQty")));
        assertEquals(0, new BigDecimal("500.0000").compareTo((BigDecimal) items10.get(1).get("requiredConsumptionQty")));

        // 20 kg: Rice = 7700.0000 g, Oil = 1000.0000 ml
        Map<String, Object> scale20 = recipeProductionService.scaleRecipe(company, 50L, new BigDecimal("20"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items20 = (List<Map<String, Object>>) scale20.get("items");
        assertEquals(0, new BigDecimal("7700.0000").compareTo((BigDecimal) items20.get(0).get("requiredConsumptionQty")));
        assertEquals(0, new BigDecimal("1000.0000").compareTo((BigDecimal) items20.get(1).get("requiredConsumptionQty")));
    }

    @Test
    void productionBatchLifecycleIdempotencyAndCancellationStockReversal() {
        Dish biryani = dish(1L, "Chicken Biryani", "280");
        InvMaterial rice = material(11L, "Rice", "kg", "g", "1000", "10000", "0.10", kitchenStore);

        InvRecipe recipe = new InvRecipe();
        recipe.setId(50L);
        recipe.setCompany(company);
        recipe.setDish(biryani);
        recipe.setYieldQuantity(BigDecimal.ONE);
        recipe.setYieldUnit("kg");
        recipe.setConsumptionMode("BATCH_PRODUCTION");
        InvRecipeItem item = new InvRecipeItem();
        item.setMaterial(rice);
        item.setQuantity(new BigDecimal("0.4"));
        item.setQuantityPerServing(new BigDecimal("0.4"));
        item.setUnit("kg");
        item.setPrepLossPercent(BigDecimal.ZERO);
        recipe.getItems().add(item);

        InvLocationStock locStock = locStock(kitchenStore, rice, "10000");
        InvStockBatch stockBatch = stockBatch(500L, kitchenStore, rice, "10000", "0.10", LocalDate.now().plusDays(30));

        when(recipeRepo.findByIdAndCompany(50L, company)).thenReturn(Optional.of(recipe));
        when(productionRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());

        InvProductionBatch[] holder = new InvProductionBatch[1];
        when(productionRepo.save(any(InvProductionBatch.class))).thenAnswer(inv -> {
            InvProductionBatch b = inv.getArgument(0);
            if (b.getId() == null) b.setId(700L);
            holder[0] = b;
            return b;
        });
        when(productionRepo.findByIdAndCompany(700L, company)).thenAnswer(inv -> Optional.ofNullable(holder[0]));
        when(movementRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, rice)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(eq(company), eq(rice), eq(kitchenStore), any(BigDecimal.class))).thenReturn(List.of(stockBatch));
        when(dishStockRepo.findByCompanyAndBranchAndDish(company, mainBranch, biryani)).thenReturn(Optional.empty());

        // 1. DRAFT -> no deduction
        Map<String, Object> draft = recipeProductionService.createProductionBatch(company, mainBranch, Map.of(
                "recipeId", 50L, "plannedQty", "10", "status", "DRAFT", "idempotencyKey", "batch-10kg"
        ), "chef@billipop.com");
        assertEquals("DRAFT", draft.get("status"));
        assertEquals(0, new BigDecimal("10000").compareTo(rice.getCurrentStock()));

        // 2. IN_PROGRESS -> still no deduction
        Map<String, Object> started = recipeProductionService.startProductionBatch(company, mainBranch, 700L, "chef@billipop.com");
        assertEquals("IN_PROGRESS", started.get("status"));
        assertEquals(0, new BigDecimal("10000").compareTo(rice.getCurrentStock()));

        // 3. COMPLETED -> deducts 4000 g (10 * 0.4 kg) and adds 10 kg InvDishStock
        Map<String, Object> completed = recipeProductionService.confirmProductionBatch(
                company, mainBranch, 700L, Map.of("actualProducedQty", "10"), "chef@billipop.com");
        assertEquals("COMPLETED", completed.get("status"));
        assertEquals(0, new BigDecimal("6000.0000").compareTo(rice.getCurrentStock()));
        verify(dishStockRepo, times(1)).save(argThat(ds -> new BigDecimal("10").compareTo(ds.getQuantity()) == 0));

        // 4. Duplicate confirm -> idempotent replay, NO second deduction
        Map<String, Object> replay = recipeProductionService.confirmProductionBatch(
                company, mainBranch, 700L, Map.of("actualProducedQty", "10"), "chef@billipop.com");
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));
        assertEquals(0, new BigDecimal("6000.0000").compareTo(rice.getCurrentStock()));

        // 5. CANCELLED -> restores 4000 g back to 10000 g
        InvDishStock existingDishStock = new InvDishStock();
        existingDishStock.setCompany(company);
        existingDishStock.setBranch(mainBranch);
        existingDishStock.setDish(biryani);
        existingDishStock.setQuantity(new BigDecimal("10"));
        when(dishStockRepo.findByCompanyAndBranchAndDish(company, mainBranch, biryani)).thenReturn(Optional.of(existingDishStock));

        Map<String, Object> cancelled = recipeProductionService.cancelProductionBatch(company, mainBranch, 700L, "manager@billipop.com");
        assertEquals("CANCELLED", cancelled.get("status"));
        assertEquals(0, new BigDecimal("10000.0000").compareTo(rice.getCurrentStock()));
        assertEquals(0, BigDecimal.ZERO.compareTo(existingDishStock.getQuantity()));
    }

    @Test
    void posModelABatchVsModelBMadeToOrderWithoutDoubleDeductionAndWithRefundReversal() {
        // Model A: Batch Production -> POS reduces finished dish stock only, NOT raw materials
        Dish biryani = dish(1L, "Chicken Biryani", "300");
        InvMaterial rice = material(11L, "Rice", "kg", "g", "1000", "5000", "0.10", kitchenStore);
        InvRecipe batchRecipe = new InvRecipe();
        batchRecipe.setCompany(company);
        batchRecipe.setDish(biryani);
        batchRecipe.setYieldQuantity(BigDecimal.ONE);
        batchRecipe.setConsumptionMode("BATCH_PRODUCTION");
        InvRecipeItem ri = new InvRecipeItem();
        ri.setMaterial(rice);
        ri.setQuantity(new BigDecimal("250"));
        ri.setQuantityPerServing(new BigDecimal("250"));
        ri.setUnit("g");
        batchRecipe.getItems().add(ri);

        InvDishStock dishStock = new InvDishStock();
        dishStock.setCompany(company);
        dishStock.setBranch(secondaryBranch);
        dishStock.setDish(biryani);
        dishStock.setQuantity(new BigDecimal("10"));

        CustomerOrder orderA = new CustomerOrder();
        orderA.setId(901L);
        orderA.setOrderNumber("ORD-901");
        orderA.setCompany(company);
        orderA.setBranch(secondaryBranch);
        orderA.setStatus("Pending");
        OrderItem oiA = new OrderItem();
        oiA.setDish(biryani);
        oiA.setQuantity(3);
        orderA.setItems(new ArrayList<>(List.of(oiA)));

        // Pending order does not deduct yet
        recipeProductionService.deductForSoldOrder(orderA, "pos@billipop.com");
        assertFalse(Boolean.TRUE.equals(orderA.getInventoryDeducted()));

        orderA.setStatus("Completed");
        when(recipeRepo.findByCompanyAndDish(company, biryani)).thenReturn(Optional.of(batchRecipe));
        when(dishStockRepo.findByCompanyAndBranchAndDish(company, secondaryBranch, biryani)).thenReturn(Optional.of(dishStock));

        recipeProductionService.deductForSoldOrder(orderA, "pos@billipop.com");
        assertTrue(orderA.getInventoryDeducted());
        assertEquals(0, new BigDecimal("7").compareTo(dishStock.getQuantity()));
        assertEquals(0, new BigDecimal("5000").compareTo(rice.getCurrentStock())); // Raw ingredients untouched!

        // Repeat call is a no-op
        recipeProductionService.deductForSoldOrder(orderA, "pos@billipop.com");
        assertEquals(0, new BigDecimal("7").compareTo(dishStock.getQuantity()));

        // Refund restores finished dish stock
        recipeProductionService.restoreForCancelledOrRefundedOrder(orderA, "Customer refund", "mgr@billipop.com");
        assertTrue(orderA.getInventoryRestored());
        assertEquals(0, new BigDecimal("10").compareTo(dishStock.getQuantity()));

        // Model B: Made-to-order -> POS deducts raw materials once and reverses cleanly on cancel/refund
        Dish dosa = dish(2L, "Masala Dosa", "120");
        InvMaterial batter = material(15L, "Batter", "kg", "g", "1000", "2000", "0.05", kitchenStore);
        InvRecipe mtoRecipe = new InvRecipe();
        mtoRecipe.setCompany(company);
        mtoRecipe.setDish(dosa);
        mtoRecipe.setYieldQuantity(BigDecimal.ONE);
        mtoRecipe.setConsumptionMode("MADE_TO_ORDER");
        InvRecipeItem mtoItem = new InvRecipeItem();
        mtoItem.setMaterial(batter);
        mtoItem.setQuantity(new BigDecimal("200"));
        mtoItem.setQuantityPerServing(new BigDecimal("200"));
        mtoItem.setUnit("g");
        mtoRecipe.getItems().add(mtoItem);

        InvLocationStock batterLocStock = locStock(kitchenStore, batter, "2000");
        InvStockBatch batterBatch = stockBatch(510L, kitchenStore, batter, "2000", "0.05", null);

        CustomerOrder orderB = new CustomerOrder();
        orderB.setId(902L);
        orderB.setOrderNumber("ORD-902");
        orderB.setCompany(company);
        orderB.setBranch(mainBranch);
        orderB.setStatus("Completed");
        OrderItem oiB = new OrderItem();
        oiB.setDish(dosa);
        oiB.setQuantity(2);
        orderB.setItems(new ArrayList<>(List.of(oiB)));

        when(recipeRepo.findByCompanyAndDish(company, dosa)).thenReturn(Optional.of(mtoRecipe));
        when(movementRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, batter)).thenReturn(Optional.of(batterLocStock));
        when(batchRepo.findAvailableBatchesFefo(eq(company), eq(batter), eq(kitchenStore), any(BigDecimal.class))).thenReturn(List.of(batterBatch));

        recipeProductionService.deductForSoldOrder(orderB, "cashier@billipop.com");
        assertTrue(orderB.getInventoryDeducted());
        assertEquals(0, new BigDecimal("1600.0000").compareTo(batter.getCurrentStock()));

        recipeProductionService.restoreForCancelledOrRefundedOrder(orderB, "Order cancelled", "mgr@billipop.com");
        assertTrue(orderB.getInventoryRestored());
        assertEquals(0, new BigDecimal("2000.0000").compareTo(batter.getCurrentStock()));
    }

    @Test
    void actualUsageAndAutomaticVarianceDetectionRequiresManagerReviewForExcessUsage() {
        Dish biryani = dish(1L, "Biryani", "300");
        InvMaterial rice = material(11L, "Rice", "g", "g", "1", "10000", "0.10", kitchenStore);
        rice.setAcceptableVariancePercent(new BigDecimal("5.00"));

        InvRecipe recipe = new InvRecipe();
        recipe.setId(55L);
        recipe.setCompany(company);
        recipe.setDish(biryani);
        recipe.setYieldQuantity(BigDecimal.ONE);
        recipe.setYieldUnit("batch");
        recipe.setConsumptionMode("MADE_TO_ORDER");
        InvRecipeItem rItem = new InvRecipeItem();
        rItem.setMaterial(rice);
        rItem.setQuantity(new BigDecimal("2000"));
        rItem.setQuantityPerServing(new BigDecimal("2000"));
        rItem.setUnit("g");
        rItem.setAcceptableVariancePercent(new BigDecimal("5.00"));
        recipe.getItems().add(rItem);

        InvProductionBatch batch = new InvProductionBatch();
        batch.setId(710L);
        batch.setBatchNumber("PRD-710");
        batch.setCompany(company);
        batch.setBranch(mainBranch);
        batch.setRecipe(recipe);
        batch.setDish(biryani);
        batch.setPlannedQty(BigDecimal.ONE);
        batch.setYieldUnit("batch");
        batch.setStatus("IN_PROGRESS");

        InvLocationStock locStock = locStock(kitchenStore, rice, "10000");
        InvStockBatch stockBatch = stockBatch(520L, kitchenStore, rice, "10000", "0.10", null);
        when(productionRepo.findByIdAndCompany(710L, company)).thenReturn(Optional.of(batch));
        when(productionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(movementRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, rice)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(eq(company), eq(rice), eq(kitchenStore), any(BigDecimal.class))).thenReturn(List.of(stockBatch));

        Map<Long, InvProductionVariance> savedVariances = new LinkedHashMap<>();
        AtomicLong varSeq = new AtomicLong(800L);
        when(varianceRepo.save(any(InvProductionVariance.class))).thenAnswer(inv -> {
            InvProductionVariance v = inv.getArgument(0);
            if (v.getId() == null) v.setId(varSeq.getAndIncrement());
            savedVariances.put(v.getId(), v);
            return v;
        });

        // 2500 g actual vs 2000 g expected => +25% excess (> 5% limit)
        recipeProductionService.confirmProductionBatch(company, mainBranch, 710L, Map.of(
                "actualProducedQty", "1",
                "actualItems", List.of(Map.of("materialId", 11L, "actualQty", "2500", "wasteReason", "SPILLAGE"))
        ), "chef@billipop.com");

        assertEquals(1, savedVariances.size());
        InvProductionVariance v = savedVariances.get(800L);
        assertEquals("UNEXPLAINED_VARIANCE", v.getClassification());
        assertEquals("PENDING_REVIEW", v.getReviewStatus());
        assertEquals(0, new BigDecimal("500.0000").compareTo(v.getVarianceQty()));
        assertEquals(0, new BigDecimal("25.00").compareTo(v.getVariancePercent()));
        // CRITICAL RULE: excess usage is NOT automatically confirmed as waste!
        verify(wasteRepo, never()).save(any(InvWasteEntry.class));

        // Now manager reviews & confirms as CONFIRMED_WASTE -> creates InvWasteEntry
        when(varianceRepo.findByIdAndCompany(800L, company)).thenReturn(Optional.of(v));
        when(wasteRepo.save(any(InvWasteEntry.class))).thenAnswer(inv -> inv.getArgument(0));
        Map<String, Object> reviewed = controlService.reviewProductionVariance(company, mainBranch, 800L, Map.of(
                "decision", "APPROVED_AS_WASTE",
                "wasteReason", "SPILLAGE",
                "reviewNotes", "Confirmed pot overflow"
        ), "manager@billipop.com");
        assertEquals("CONFIRMED_WASTE", reviewed.get("classification"));
        assertEquals("APPROVED_AS_WASTE", reviewed.get("reviewStatus"));
        verify(wasteRepo, times(1)).save(any(InvWasteEntry.class));

        // Normal variance (+2% within 5% threshold) -> auto-classified NORMAL_VARIANCE / AUTO_APPROVED
        InvProductionBatch normalBatch = new InvProductionBatch();
        normalBatch.setId(711L);
        normalBatch.setBatchNumber("PRD-711");
        normalBatch.setCompany(company);
        normalBatch.setBranch(mainBranch);
        normalBatch.setRecipe(recipe);
        normalBatch.setDish(biryani);
        normalBatch.setPlannedQty(BigDecimal.ONE);
        normalBatch.setStatus("PLANNED");
        when(productionRepo.findByIdAndCompany(711L, company)).thenReturn(Optional.of(normalBatch));

        recipeProductionService.confirmProductionBatch(company, mainBranch, 711L, Map.of(
                "actualProducedQty", "1",
                "actualItems", List.of(Map.of("materialId", 11L, "actualQty", "2040"))
        ), "chef@billipop.com");

        assertEquals(2, savedVariances.size());
        InvProductionVariance v2 = savedVariances.get(801L);
        assertEquals("NORMAL_VARIANCE", v2.getClassification());
        assertEquals("AUTO_RECORDED", v2.getReviewStatus());
    }

    @Test
    void fifoVsFefoAllocationStrategy() {
        // FIFO material must deduct older receivedAt batch even if another batch has earlier expiryDate
        InvMaterial flourFifo = material(21L, "Flour FIFO", "kg", "g", "1000", "2000", "0.05", kitchenStore);
        flourFifo.setAllocationStrategy("FIFO");

        InvStockBatch olderBatch = stockBatch(601L, kitchenStore, flourFifo, "500", "0.04", LocalDate.now().plusDays(90));
        olderBatch.setReceivedAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(10));
        InvStockBatch newerSoonerExpiry = stockBatch(602L, kitchenStore, flourFifo, "1500", "0.06", LocalDate.now().plusDays(3));
        newerSoonerExpiry.setReceivedAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(1));

        InvLocationStock locFifo = locStock(kitchenStore, flourFifo, "2000");
        when(movementRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, flourFifo)).thenReturn(Optional.of(locFifo));
        when(batchRepo.findAvailableBatchesFifo(eq(company), eq(flourFifo), eq(kitchenStore), any(BigDecimal.class)))
                .thenReturn(List.of(olderBatch, newerSoonerExpiry));

        ledgerService.deductStockFefo(company, mainBranch, flourFifo, kitchenStore, new BigDecimal("600"),
                "PRODUCTION_DEDUCTION", "TEST", 1L, "fifo-key", "FIFO test", "chef@billipop.com");

        assertEquals(0, BigDecimal.ZERO.compareTo(olderBatch.getRemainingQty()));
        assertEquals(0, new BigDecimal("1400").compareTo(newerSoonerExpiry.getRemainingQty()));

        // FEFO material must deduct earliest-expiring batch first
        InvMaterial milkFefo = material(22L, "Milk FEFO", "litre", "ml", "1000", "2000", "0.08", kitchenStore);
        milkFefo.setAllocationStrategy("FEFO");
        InvStockBatch expiresSoon = stockBatch(603L, kitchenStore, milkFefo, "500", "0.08", LocalDate.now().plusDays(2));
        InvStockBatch expiresLater = stockBatch(604L, kitchenStore, milkFefo, "1500", "0.08", LocalDate.now().plusDays(15));
        InvLocationStock locFefo = locStock(kitchenStore, milkFefo, "2000");

        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, milkFefo)).thenReturn(Optional.of(locFefo));
        when(batchRepo.findAvailableBatchesFefo(eq(company), eq(milkFefo), eq(kitchenStore), any(BigDecimal.class)))
                .thenReturn(List.of(expiresSoon, expiresLater));

        ledgerService.deductStockFefo(company, mainBranch, milkFefo, kitchenStore, new BigDecimal("500"),
                "PRODUCTION_DEDUCTION", "TEST", 2L, "fefo-key", "FEFO test", "chef@billipop.com");

        assertEquals(0, BigDecimal.ZERO.compareTo(expiresSoon.getRemainingQty()));
        assertEquals(0, new BigDecimal("1500").compareTo(expiresLater.getRemainingQty()));
    }

    @Test
    void autoPoNetStockFormulaMoqDuplicatePreventionAndManagerSegregationOfDuties() {
        InvVendor vendor = new InvVendor();
        vendor.setId(5L);
        vendor.setCompany(company);
        vendor.setName("Fresh Mills");
        vendor.setIsActive(true);
        vendor.setLeadTimeDays(3);

        // Rice: available = 4 kg, reorder = 10 kg, target = 30 kg, onOrder = 6 kg, reserved = 4 kg
        // Effective = 4 + 6 - 4 = 6 kg (<= 10) -> Suggested = 30 - 6 = 24 kg -> MinOrderQty = 25 kg -> 25.00 kg
        InvMaterial rice = material(31L, "Rice", "kg", "kg", "1", "4", "60", kitchenStore);
        rice.setReorderLevel(new BigDecimal("10"));
        rice.setTargetStock(new BigDecimal("30"));
        rice.setMinOrderQty(new BigDecimal("25"));
        rice.setDefaultVendor(vendor);

        InvPurchaseOrder openPo = new InvPurchaseOrder();
        openPo.setId(88L);
        openPo.setCompany(company);
        openPo.setStatus("APPROVED");
        InvPurchaseOrderItem openPoItem = new InvPurchaseOrderItem();
        openPoItem.setMaterial(rice);
        openPoItem.setOrderedQty(new BigDecimal("6"));
        openPoItem.setReceivedQty(BigDecimal.ZERO);
        openPo.getItems().add(openPoItem);

        InvProductionBatch plannedBatch = new InvProductionBatch();
        plannedBatch.setCompany(company);
        plannedBatch.setStatus("PLANNED");
        InvProductionBatchItem resItem = new InvProductionBatchItem();
        resItem.setMaterial(rice);
        resItem.setExpectedQty(new BigDecimal("4"));
        plannedBatch.getItems().add(resItem);

        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(List.of(rice));
        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(openPo));
        when(productionRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(plannedBatch));
        when(vendorRepo.findByIdAndCompany(5L, company)).thenReturn(Optional.of(vendor));
        when(materialRepo.findByIdAndCompany(31L, company)).thenReturn(Optional.of(rice));
        when(vendorPriceRepo.findByVendorAndMaterial(vendor, rice)).thenReturn(Optional.empty());

        InvPurchaseOrder[] savedPoHolder = new InvPurchaseOrder[1];
        when(poRepo.save(any(InvPurchaseOrder.class))).thenAnswer(inv -> {
            InvPurchaseOrder po = inv.getArgument(0);
            if (po.getId() == null) po.setId(99L);
            savedPoHolder[0] = po;
            return po;
        });
        when(poRepo.findByIdAndCompany(99L, company)).thenAnswer(inv -> Optional.ofNullable(savedPoHolder[0]));

        List<Map<String, Object>> createdPos = procurementService.createAutoPurchaseOrders(company, mainBranch, "storekeeper@billipop.com");
        assertEquals(1, createdPos.size());
        Map<String, Object> po = createdPos.get(0);
        assertEquals("PENDING_APPROVAL", po.get("status"));
        assertEquals(Boolean.TRUE, po.get("autoGenerated"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> poItems = (List<Map<String, Object>>) po.get("items");
        assertEquals(0, new BigDecimal("25").compareTo((BigDecimal) poItems.get(0).get("orderedQty")));

        // Duplicate prevention: once pending auto-PO exists, createAutoPurchaseOrders returns empty list
        when(poRepo.findByCompanyAndStatusIn(eq(company), anyList())).thenReturn(List.of(openPo, savedPoHolder[0]));
        assertTrue(procurementService.createAutoPurchaseOrders(company, mainBranch, "storekeeper@billipop.com").isEmpty());

        // Self-approval blocked
        assertThrows(SecurityException.class, () ->
                procurementService.approvePurchaseOrder(company, 99L, "storekeeper@billipop.com", true));
        // Unauthorized approver blocked
        assertThrows(SecurityException.class, () ->
                procurementService.approvePurchaseOrder(company, 99L, "chef@billipop.com", false));
        // Manager approves cleanly
        Map<String, Object> approved = procurementService.approvePurchaseOrder(company, 99L, "manager@billipop.com", true);
        assertEquals("APPROVED", approved.get("status"));
    }

    @Test
    void whatsappDispatchRejectsUnapprovedPoUnverifiedVendorDistinguishesSentFromDeliveredAndRetries() throws Exception {
        InvVendor vendor = new InvVendor();
        vendor.setId(5L);
        vendor.setCompany(company);
        vendor.setName("Sandeep Suppliers");
        vendor.setWhatsappNumber("+919876543210");
        vendor.setWhatsappVerified(false);

        InvPurchaseOrder po = new InvPurchaseOrder();
        po.setId(101L);
        po.setCompany(company);
        po.setBranch(mainBranch);
        po.setPoNumber("PO-101");
        po.setVendor(vendor);
        po.setStatus("PENDING_APPROVAL");
        po.setTotalAmount(new BigDecimal("2140.00"));

        when(poRepo.findByIdAndCompany(101L, company)).thenReturn(Optional.of(po));
        // Unapproved PO blocked
        assertThrows(IllegalStateException.class, () ->
                whatsAppService.sendPurchaseOrderToVendor(company, mainBranch, 101L, "mgr@billipop.com"));

        // Unverified vendor blocked even after approval
        po.setStatus("APPROVED");
        assertThrows(SecurityException.class, () ->
                whatsAppService.sendPurchaseOrderToVendor(company, mainBranch, 101L, "mgr@billipop.com"));

        // Enable verified vendor & WhatsApp API with mock HttpClient returning 500 first, then 200
        vendor.setWhatsappVerified(true);
        whatsAppService.setApiConfig(true, "https://graph.facebook.com/v21.0", "123456", "secret-token");

        AtomicInteger callCount = new AtomicInteger(0);
        HttpClient mockClient = mock(HttpClient.class);
        when(mockClient.send(any(HttpRequest.class), any())).thenAnswer(inv -> {
            int n = callCount.incrementAndGet();
            return new FakeHttpResponse(n == 1 ? 500 : 200,
                    n == 1 ? "{\"error\":\"rate limit\"}" : "{\"messages\":[{\"id\":\"wamid.HBgM91\"}]}");
        });
        whatsAppService.setHttpClient(mockClient);

        InvWhatsappLog[] logHolder = new InvWhatsappLog[1];
        when(whatsappLogRepo.save(any(InvWhatsappLog.class))).thenAnswer(inv -> {
            InvWhatsappLog l = inv.getArgument(0);
            if (l.getId() == null) l.setId(301L);
            logHolder[0] = l;
            return l;
        });
        when(whatsappLogRepo.findByIdAndCompany(301L, company)).thenAnswer(inv -> Optional.ofNullable(logHolder[0]));

        // First attempt -> FAILED
        Map<String, Object> failedDto = whatsAppService.sendPurchaseOrderToVendor(company, mainBranch, 101L, "mgr@billipop.com");
        assertEquals("FAILED", failedDto.get("status"));
        assertEquals(0, failedDto.get("retryCount"));

        // Retry -> HTTP 200 -> SENT (must NOT falsely mark DELIVERED!)
        Map<String, Object> sentDto = whatsAppService.retryMessage(company, 301L, "mgr@billipop.com");
        assertEquals("SENT", sentDto.get("status"));
        assertEquals(1, sentDto.get("retryCount"));
        assertEquals("wamid.HBgM91", sentDto.get("providerMessageId"));
        assertNull(sentDto.get("deliveredAt"));

        // Delivery webhook -> DELIVERED
        when(whatsappLogRepo.findByProviderMessageId("wamid.HBgM91")).thenReturn(Optional.of(logHolder[0]));
        whatsAppService.handleWebhookStatusUpdate("wamid.HBgM91", "delivered");
        assertEquals("DELIVERED", logHolder[0].getStatus());
        assertNotNull(logHolder[0].getDeliveredAt());
    }

    @Test
    void invoiceOcrExtractsRealSamplePdfComparesPoDetectsDiscrepanciesBlocksDuplicatesAndNeverTouchesStock() throws Exception {
        Path samplePdf = Paths.get("src/test/resources/sandeep_suppliers_sample_invoice.pdf");
        byte[] pdfBytes = Files.readAllBytes(samplePdf);
        MockMultipartFile file = new MockMultipartFile("file", "sandeep_suppliers_sample_invoice.pdf", "application/pdf", pdfBytes);

        InvVendor sandeep = new InvVendor();
        sandeep.setId(5L);
        sandeep.setCompany(company);
        sandeep.setName("Sandeep Suppliers");

        InvMaterial chicken = material(41L, "Chicken", "kg", "kg", "1", "0", "200", kitchenStore);
        InvMaterial rice = material(42L, "Rice", "kg", "kg", "1", "0", "60", kitchenStore);

        // PO expects 10 kg Chicken @ 200, 10 kg Rice @ 60 (Invoice has Chicken 7 kg @ 220 -> SHORT_DELIVERY + price diff, Rice 10 kg @ 60 -> MATCHED)
        InvPurchaseOrder po = new InvPurchaseOrder();
        po.setId(105L);
        po.setCompany(company);
        po.setBranch(mainBranch);
        po.setVendor(sandeep);
        po.setPoNumber("PO-AUTO-728-13");
        po.setStatus("APPROVED");
        po.setTotalAmount(new BigDecimal("2600.00"));
        InvPurchaseOrderItem pi1 = new InvPurchaseOrderItem();
        pi1.setMaterial(chicken);
        pi1.setOrderedQty(new BigDecimal("10"));
        pi1.setReceivedQty(BigDecimal.ZERO);
        pi1.setUnitPrice(new BigDecimal("200"));
        InvPurchaseOrderItem pi2 = new InvPurchaseOrderItem();
        pi2.setMaterial(rice);
        pi2.setOrderedQty(new BigDecimal("10"));
        pi2.setReceivedQty(BigDecimal.ZERO);
        pi2.setUnitPrice(new BigDecimal("60"));
        po.getItems().addAll(List.of(pi1, pi2));

        when(invoiceRepo.findByCompanyAndFileSha256(eq(company), anyString())).thenReturn(Optional.empty());
        when(poRepo.findByIdAndCompany(105L, company)).thenReturn(Optional.of(po));
        when(vendorRepo.findByIdAndCompany(5L, company)).thenReturn(Optional.of(sandeep));
        when(invoiceRepo.findByCompanyAndVendorAndInvoiceNumberIgnoreCase(company, sandeep, "SAN-INV-001")).thenReturn(Optional.empty());
        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(List.of(chicken, rice));
        when(invoiceRepo.save(any(InvVendorInvoice.class))).thenAnswer(inv -> {
            InvVendorInvoice i = inv.getArgument(0);
            i.setId(401L);
            return i;
        });

        Map<String, Object> parsed = invoiceOcrService.uploadAndParseInvoice(
                company, mainBranch, file, 105L, 5L, "AUTOMATIC", null, "storekeeper@billipop.com");

        assertEquals("Sandeep Suppliers", parsed.get("extractedVendorName"));
        assertEquals("29AABCS1234F1Z5", parsed.get("extractedGstin"));
        assertEquals("SAN-INV-001", parsed.get("invoiceNumber"));
        assertEquals("DISCREPANCY_REVIEW", parsed.get("status"));
        assertEquals(0, new BigDecimal("2140.00").compareTo((BigDecimal) parsed.get("totalAmount")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) parsed.get("items");
        assertEquals(2, lines.size());
        assertEquals("SHORT_DELIVERY", lines.get(0).get("matchStatus"));
        assertEquals(0, new BigDecimal("-3").compareTo((BigDecimal) lines.get(0).get("differenceQty")));
        assertEquals("MATCHED", lines.get(1).get("matchStatus"));

        // SECURITY RULE: Invoice upload NEVER updates stock!
        assertEquals(0, BigDecimal.ZERO.compareTo(chicken.getCurrentStock()));
        assertEquals(0, BigDecimal.ZERO.compareTo(rice.getCurrentStock()));
        verify(locationStockRepo, never()).save(any());

        // Duplicate invoice upload rejected (SHA-256 or vendor+invoiceNumber)
        when(invoiceRepo.findByCompanyAndFileSha256(eq(company), anyString()))
                .thenReturn(Optional.of(new InvVendorInvoice()));
        assertThrows(IllegalStateException.class, () ->
                invoiceOcrService.uploadAndParseInvoice(company, mainBranch, file, 105L, 5L, "AUTOMATIC", null, "storekeeper@billipop.com"));

        // Goods receiving rejects unapproved PO and honors idempotencyKey
        InvPurchaseOrder pendingPo = new InvPurchaseOrder();
        pendingPo.setId(106L);
        pendingPo.setCompany(company);
        pendingPo.setVendor(sandeep);
        pendingPo.setStatus("PENDING_APPROVAL");
        when(poRepo.findByIdAndCompany(106L, company)).thenReturn(Optional.of(pendingPo));
        when(locationRepo.findByIdAndCompany(100L, company)).thenReturn(Optional.of(kitchenStore));
        assertThrows(IllegalStateException.class, () ->
                procurementService.receiveGoods(company, mainBranch, Map.of(
                        "purchaseOrderId", 106L, "vendorId", 5L, "locationId", 100L,
                        "items", List.of(Map.of("materialId", 41L, "receivedQty", "7", "unitCost", "220"))
                ), "storekeeper@billipop.com"));

        // Valid GRN with idempotencyKey -> updates stock once; duplicate replay does not double-add
        InvGoodsReceipt existingGrn = new InvGoodsReceipt();
        existingGrn.setId(900L);
        existingGrn.setGrnNumber("GRN-900");
        existingGrn.setVendor(sandeep);
        existingGrn.setLocation(kitchenStore);
        when(grnRepo.findByCompanyAndIdempotencyKey(company, "grn-idem-1")).thenReturn(Optional.of(existingGrn));
        Map<String, Object> replayGrn = procurementService.receiveGoods(company, mainBranch, Map.of(
                "purchaseOrderId", 105L, "vendorId", 5L, "locationId", 100L,
                "idempotencyKey", "grn-idem-1",
                "items", List.of(Map.of("materialId", 41L, "receivedQty", "7", "unitCost", "220"))
        ), "storekeeper@billipop.com");
        assertEquals(Boolean.TRUE, replayGrn.get("idempotentReplay"));
        assertEquals(0, BigDecimal.ZERO.compareTo(chicken.getCurrentStock()));
    }

    @Test
    void concurrentStockDeductionsRespectLockingAndNeverGoNegative() throws Exception {
        InvMaterial oil = material(51L, "Sunflower Oil", "ml", "ml", "1", "500", "0.20", kitchenStore);
        InvLocationStock locStock = locStock(kitchenStore, oil, "500");
        InvStockBatch batch = stockBatch(650L, kitchenStore, oil, "500", "0.20", null);

        when(movementRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, oil)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(eq(company), eq(oil), eq(kitchenStore), any(BigDecimal.class))).thenReturn(List.of(batch));

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);
        AtomicLong seq = new AtomicLong(1);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    ledgerService.deductStock(company, mainBranch, oil, kitchenStore, new BigDecimal("150"),
                            "PRODUCTION_DEDUCTION", "CONCURRENT", seq.getAndIncrement(),
                            "conc-" + seq.getAndIncrement(), "Concurrent test", null, "chef@billipop.com", false);
                    succeeded.incrementAndGet();
                } catch (IllegalStateException expected) {
                    rejected.incrementAndGet();
                }
                return null;
            }));
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(3, succeeded.get());
        assertEquals(5, rejected.get());
        assertEquals(0, new BigDecimal("50.0000").compareTo(oil.getCurrentStock()));
        assertEquals(0, new BigDecimal("50").compareTo(locStock.getQuantity()));
        assertEquals(0, new BigDecimal("50").compareTo(batch.getRemainingQty()));
    }

    @Test
    void rbacPermissionsAndBranchSpoofingPrevention() {
        Role chefRole = new Role();
        chefRole.setName("Chef");
        chefRole.setCompany(company);
        User chef = new User();
        chef.setEmail("chef@billipop.com");
        chef.setCompany(company);
        chef.setRole(chefRole);
        chef.setBranch(mainBranch);

        when(rolePrivilegeRepo.findByRole(chefRole)).thenReturn(List.of());
        Set<InventoryPermission> chefPerms = contextService.resolvePermissions(chef);
        assertFalse(chefPerms.contains(InventoryPermission.MANAGE_RECIPES));
        assertTrue(chefPerms.contains(InventoryPermission.MANAGE_PRODUCTION));
        assertTrue(chefPerms.contains(InventoryPermission.RECORD_WASTE));
        assertFalse(chefPerms.contains(InventoryPermission.APPROVE_PO));
        assertFalse(chefPerms.contains(InventoryPermission.MANAGE_STORAGE));

        Role managerRole = new Role();
        managerRole.setName("Manager");
        managerRole.setCompany(company);
        User manager = new User();
        manager.setEmail("manager@billipop.com");
        manager.setCompany(company);
        manager.setRole(managerRole);
        when(rolePrivilegeRepo.findByRole(managerRole)).thenReturn(List.of());
        Set<InventoryPermission> mgrPerms = contextService.resolvePermissions(manager);
        assertTrue(mgrPerms.contains(InventoryPermission.APPROVE_PO));
        assertTrue(mgrPerms.contains(InventoryPermission.REVIEW_VARIANCE));

        // Branch-restricted user cannot spoof X-Branch-Id of secondaryBranch
        when(userRepo.findByEmail("chef@billipop.com")).thenReturn(Optional.of(chef));
        when(branchRepo.findById(20L)).thenReturn(Optional.of(secondaryBranch));
        when(branchRepo.findById(10L)).thenReturn(Optional.of(mainBranch));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("chef@billipop.com", "n/a", List.of()));
        try {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getHeader("X-Branch-Id")).thenReturn("20");
            assertThrows(SecurityException.class, () -> contextService.resolveBranch(company, req));

            when(req.getHeader("X-Branch-Id")).thenReturn("10");
            assertEquals(10L, contextService.resolveBranch(company, req).getId());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void intelligenceReportComputesFoodCostPercentBranchValuationVendorMetricsAndBranchFilter() {
        InvVendor vendor = new InvVendor();
        vendor.setId(5L);
        vendor.setCompany(company);
        vendor.setName("Sandeep Suppliers");
        InvMaterial chicken = material(41L, "Chicken", "kg", "kg", "1", "20", "220", kitchenStore);
        chicken.setDefaultVendor(vendor);

        InvStockMovement mProd = new InvStockMovement();
        mProd.setCompany(company);
        mProd.setBranch(mainBranch);
        mProd.setMaterial(chicken);
        mProd.setLocation(kitchenStore);
        mProd.setMovementType("PRODUCTION_DEDUCTION");
        mProd.setQuantityDelta(new BigDecimal("-5"));
        mProd.setUnitCost(new BigDecimal("220"));
        mProd.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));

        CustomerOrder completedOrder = new CustomerOrder();
        completedOrder.setCompany(company);
        completedOrder.setBranch(mainBranch);
        completedOrder.setStatus("Completed");
        completedOrder.setTotalAmount(new BigDecimal("4000.00"));
        completedOrder.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));

        InvPurchaseOrder poMain = new InvPurchaseOrder();
        poMain.setId(120L);
        poMain.setCompany(company);
        poMain.setBranch(mainBranch);
        poMain.setVendor(vendor);
        poMain.setStatus("RECEIVED");
        poMain.setTotalAmount(new BigDecimal("2200.00"));
        poMain.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));

        InvPurchaseOrder poOtherBranch = new InvPurchaseOrder();
        poOtherBranch.setId(121L);
        poOtherBranch.setCompany(company);
        poOtherBranch.setBranch(secondaryBranch);
        poOtherBranch.setVendor(vendor);
        poOtherBranch.setStatus("PENDING_APPROVAL");
        poOtherBranch.setTotalAmount(new BigDecimal("999.00"));
        poOtherBranch.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));

        InvLocationStock mainLocStock = locStock(kitchenStore, chicken, "20");
        mainLocStock.setBranch(mainBranch);

        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(List.of(chicken));
        when(movementRepo.findTop200ByCompanyOrderByCreatedAtDescIdDesc(company)).thenReturn(List.of(mProd));
        when(orderRepo.findByCompanyAndBranchIdAndCreatedAtBetweenOrderByIdDesc(eq(company), eq(10L), any(), any()))
                .thenReturn(List.of(completedOrder));
        when(productionRepo.findByCompanyOrderByCreatedAtDesc(company)).thenReturn(List.of());
        when(varianceRepo.findByCompanyOrderByCreatedAtDesc(company)).thenReturn(List.of());
        when(poRepo.findByCompanyOrderByCreatedAtDesc(company)).thenReturn(List.of(poMain, poOtherBranch));
        when(invoiceRepo.findByCompanyOrderByCreatedAtDesc(company)).thenReturn(List.of());
        when(branchRepo.findByCompany(company)).thenReturn(List.of(mainBranch, secondaryBranch));
        when(locationStockRepo.findByCompany(company)).thenReturn(List.of(mainLocStock));

        Map<String, Object> report = controlService.getIntelligenceReport(
                company, 10L, LocalDate.now().minusDays(7), LocalDate.now(), null, null, null, 5L);

        assertEquals(0, new BigDecimal("4000.00").compareTo((BigDecimal) report.get("posRevenue")));
        assertEquals(0, new BigDecimal("1100.00").compareTo((BigDecimal) report.get("totalConsumptionCost")));
        // 1100 / 4000 * 100 = 27.50%
        assertEquals(0, new BigDecimal("27.50").compareTo((BigDecimal) report.get("foodCostPercent")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> vendorPerf = (List<Map<String, Object>>) report.get("vendorPerformance");
        assertEquals(1, vendorPerf.size());
        // Branch 10 filter includes only poMain (not poOtherBranch)
        assertEquals(1, vendorPerf.get(0).get("poCount"));
        assertEquals(0, new BigDecimal("2200.00").compareTo((BigDecimal) vendorPerf.get(0).get("totalSpend")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> branchVals = (List<Map<String, Object>>) report.get("branchInventory");
        assertEquals(2, branchVals.size());
        assertEquals(0, new BigDecimal("4400.00").compareTo((BigDecimal) branchVals.get(0).get("stockValuation")));
    }

    @Test
    void unmappedDishesReportMissingWithoutDemoEstimatesAndScalingRequiresMappedRecipe() {
        DishCategory biryaniCat = new DishCategory();
        biryaniCat.setId(5L);
        biryaniCat.setCompany(company);
        biryaniCat.setName("Biryani & Rice");

        Dish vegBiryani = dish(88L, "Veg Dum Biryani", "280");
        vegBiryani.setCategory(biryaniCat);

        InvMaterial basmatiRice = material(10L, "Basmati Rice", "kg", "g", "1000", "5000", "0.12", kitchenStore);
        basmatiRice.setPurchasePrice(new BigDecimal("120.00"));

        when(dishRepo.findByCompany(company)).thenReturn(List.of(vegBiryani));
        when(recipeRepo.findByCompanyOrderByUpdatedAtDesc(company)).thenReturn(List.of());
        when(materialRepo.findByCompanyAndIsActiveTrueOrderByNameAsc(company)).thenReturn(List.of(basmatiRice));
        when(dishRepo.findById(88L)).thenReturn(Optional.of(vegBiryani));

        List<Map<String, Object>> catalog = recipeProductionService.listDishCatalog(company);
        assertEquals(1, catalog.size());
        Map<String, Object> entry = catalog.get(0);
        assertEquals(Boolean.FALSE, entry.get("mapped"));
        assertEquals("Not Mapped", entry.get("recipeStatus"));
        assertEquals("MISSING", entry.get("approvalStatus"));
        assertEquals(Boolean.FALSE, entry.get("isDemoEstimate"));
        assertNull(entry.get("demoEstimate"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) entry.get("totalRecipeCost")));

        assertThrows(IllegalArgumentException.class, () ->
                recipeProductionService.scaleDishEstimate(company, 88L, new BigDecimal("10")));

        // Verify zero mutations to stock, materials, production batches, or recipes
        assertEquals(0, new BigDecimal("5000").compareTo(basmatiRice.getCurrentStock()));
        assertEquals(0, new BigDecimal("120.00").compareTo(basmatiRice.getPurchasePrice()));
        verifyNoInteractions(productionRepo, movementRepo);
    }

    @Test
    void clearLegacyDemoEstimatesAndRejectDuplicateIngredients() {
        Dish fries = dish(89L, "Crispy French Fries", "140");
        InvMaterial potato = material(11L, "Potato", "kg", "g", "1000", "2000", "0.04", kitchenStore);

        InvRecipe savedDemo = new InvRecipe();
        savedDemo.setId(301L);
        savedDemo.setCompany(company);
        savedDemo.setDish(fries);
        savedDemo.setRecipeStatus("ESTIMATED_NEEDS_CONFIRMATION");
        savedDemo.setIsDemoEstimate(true);
        when(recipeRepo.findByCompanyOrderByUpdatedAtDesc(company)).thenReturn(List.of(savedDemo));

        Map<String, Object> cleared = recipeProductionService.clearDemoEstimatesForCompany(company, mainBranch, "manager@billipop.com");
        assertEquals(1, cleared.get("deletedCount"));
        verify(recipeRepo, times(1)).deleteAll(argThat(list -> {
            int count = 0;
            for (InvRecipe ignored : list) count++;
            return count == 1;
        }));

        // Saving duplicate ingredient names on a recipe must fail fast
        when(dishRepo.findById(89L)).thenReturn(Optional.of(fries));
        when(materialRepo.findByIdAndCompany(11L, company)).thenReturn(Optional.of(potato));
        assertThrows(IllegalArgumentException.class, () -> recipeProductionService.saveRecipe(company, mainBranch, Map.of(
                "dishId", 89L,
                "yieldQuantity", "1",
                "items", List.of(
                        Map.of("materialId", 11L, "quantity", "100", "unit", "g"),
                        Map.of("materialId", 11L, "quantity", "50", "unit", "g")
                )
        ), "manager@billipop.com"));
    }

    @Test
    void estimatedRecipesCannotDeductStockOrRunProductionUntilAuthorizedManagerApproves() {
        Dish paneer = dish(90L, "Paneer Butter Masala", "320");
        InvMaterial paneerMat = material(12L, "Paneer", "kg", "g", "1000", "5000", "0.40", kitchenStore);
        InvLocationStock locStock = locStock(kitchenStore, paneerMat, "5000");
        InvStockBatch batch = stockBatch(600L, kitchenStore, paneerMat, "5000", "0.40", LocalDate.now().plusDays(10));

        // 1. Save as estimated demo draft with one unmapped spice ingredient
        when(dishRepo.findById(90L)).thenReturn(Optional.of(paneer));
        when(recipeRepo.findByCompanyAndDish(company, paneer)).thenReturn(Optional.empty());
        when(materialRepo.findByIdAndCompany(12L, company)).thenReturn(Optional.of(paneerMat));

        InvRecipe[] savedHolder = new InvRecipe[1];
        when(recipeRepo.save(any(InvRecipe.class))).thenAnswer(inv -> {
            InvRecipe r = inv.getArgument(0);
            if (r.getId() == null) r.setId(401L);
            savedHolder[0] = r;
            return r;
        });

        Map<String, Object> draftDto = recipeProductionService.saveRecipe(company, mainBranch, Map.of(
                "dishId", 90L,
                "yieldQuantity", "1",
                "yieldUnit", "kg",
                "recipeStatus", "ESTIMATED_NEEDS_CONFIRMATION",
                "isDemoEstimate", true,
                "items", List.of(
                        Map.of("materialId", 12L, "ingredientName", "Paneer", "quantity", "250", "unit", "g"),
                        Map.of("ingredientName", "Kasuri Methi (Unmapped)", "quantity", "10", "unit", "g", "estimatedUnitPrice", "1.50")
                )
        ), "chef@billipop.com");

        assertEquals("ESTIMATED_NEEDS_CONFIRMATION", draftDto.get("approvalStatus"));
        assertEquals(Boolean.FALSE, draftDto.get("isDemoEstimate"));
        assertEquals(Boolean.TRUE, draftDto.get("hasMissingMaterial"));

        when(recipeRepo.findByIdAndCompany(401L, company)).thenAnswer(inv -> Optional.ofNullable(savedHolder[0]));

        // 2. Estimated recipe cannot create production batches
        assertThrows(IllegalStateException.class, () -> recipeProductionService.createProductionBatch(company, mainBranch, Map.of(
                "recipeId", 401L, "plannedQty", "5", "status", "PLANNED"
        ), "chef@billipop.com"));

        // 3. Estimated recipe cannot deduct stock on POS order completion
        when(recipeRepo.findByCompanyAndDish(company, paneer)).thenAnswer(inv -> Optional.ofNullable(savedHolder[0]));
        CustomerOrder order = new CustomerOrder();
        order.setId(900L);
        order.setOrderNumber("ORD-900");
        order.setStatus("Completed");
        order.setCompany(company);
        order.setBranch(mainBranch);
        OrderItem oi = new OrderItem();
        oi.setDish(paneer);
        oi.setQuantity(2);
        order.setItems(List.of(oi));
        recipeProductionService.deductForSoldOrder(order, "pos@billipop.com");
        assertEquals(0, new BigDecimal("5000").compareTo(paneerMat.getCurrentStock()));

        // 4. Cannot confirm or approve while unmapped ingredient exists
        assertThrows(IllegalStateException.class, () -> recipeProductionService.confirmRecipe(company, mainBranch, 401L, "chef@billipop.com"));
        assertThrows(IllegalStateException.class, () -> recipeProductionService.approveRecipe(company, mainBranch, 401L, "manager@billipop.com", true));

        // 5. Remove unmapped placeholder & re-save with mapped material only -> Chef can confirm, Chef cannot approve, Manager approves
        recipeProductionService.saveRecipe(company, mainBranch, Map.of(
                "dishId", 90L,
                "yieldQuantity", "1",
                "yieldUnit", "servings",
                "recipeStatus", "ESTIMATED_NEEDS_CONFIRMATION",
                "isDemoEstimate", false,
                "items", List.of(Map.of("materialId", 12L, "ingredientName", "Paneer", "quantity", "200", "unit", "g"))
        ), "chef@billipop.com");

        Map<String, Object> confirmed = recipeProductionService.confirmRecipe(company, mainBranch, 401L, "chef@billipop.com");
        assertEquals("REVIEWED_PENDING_APPROVAL", confirmed.get("approvalStatus"));

        // Still blocked in REVIEWED_PENDING_APPROVAL until final approval
        assertThrows(IllegalStateException.class, () -> recipeProductionService.createProductionBatch(company, mainBranch, Map.of(
                "recipeId", 401L, "plannedQty", "2", "status", "COMPLETED"
        ), "chef@billipop.com"));

        // Unauthorized Chef cannot approve
        assertThrows(SecurityException.class, () -> recipeProductionService.approveRecipe(company, mainBranch, 401L, "chef@billipop.com", false));

        // Manager approves -> becomes APPROVED_OPERATIONAL
        Map<String, Object> approved = recipeProductionService.approveRecipe(company, mainBranch, 401L, "manager@billipop.com", true);
        assertEquals("APPROVED_OPERATIONAL", approved.get("approvalStatus"));
        assertEquals(Boolean.FALSE, approved.get("isDemoEstimate"));

        // Now POS sale deducts 2 * 200 g = 400 g cleanly (5000 -> 4600)
        when(movementRepo.findByCompanyAndIdempotencyKey(eq(company), anyString())).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(kitchenStore, paneerMat)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(eq(company), eq(paneerMat), eq(kitchenStore), any(BigDecimal.class))).thenReturn(List.of(batch));

        recipeProductionService.deductForSoldOrder(order, "pos@billipop.com");
        assertEquals(0, new BigDecimal("4600.0000").compareTo(paneerMat.getCurrentStock()));
    }

    private Dish dish(Long id, String name, String price) {
        Dish d = new Dish();
        d.setId(id);
        d.setCompany(company);
        d.setName(name);
        d.setPrice(new BigDecimal(price));
        return d;
    }

    private InvMaterial material(Long id, String name, String purUnit, String consUnit, String conv,
                                 String currentStock, String avgCost, InvStorageLocation defaultLoc) {
        InvMaterial m = new InvMaterial();
        m.setId(id);
        m.setCompany(company);
        m.setName(name);
        m.setPurchaseUnit(purUnit);
        m.setConsumptionUnit(consUnit);
        m.setConversionFactor(new BigDecimal(conv));
        m.setCurrentStock(new BigDecimal(currentStock));
        m.setAverageCost(new BigDecimal(avgCost));
        m.setDefaultLocation(defaultLoc);
        m.setIsActive(true);
        return m;
    }

    private InvLocationStock locStock(InvStorageLocation loc, InvMaterial mat, String qty) {
        InvLocationStock ls = new InvLocationStock();
        ls.setCompany(company);
        ls.setLocation(loc);
        ls.setMaterial(mat);
        ls.setQuantity(new BigDecimal(qty));
        return ls;
    }

    private InvStockBatch stockBatch(Long id, InvStorageLocation loc, InvMaterial mat, String qty, String cost, LocalDate expiry) {
        InvStockBatch b = new InvStockBatch();
        b.setId(id);
        b.setCompany(company);
        b.setLocation(loc);
        b.setMaterial(mat);
        b.setInitialQty(new BigDecimal(qty));
        b.setRemainingQty(new BigDecimal(qty));
        b.setUnitCost(new BigDecimal(cost));
        b.setExpiryDate(expiry);
        b.setReceivedAt(LocalDateTime.now(ZoneOffset.UTC));
        return b;
    }

    private static class FakeHttpResponse implements HttpResponse<String> {
        private final int status;
        private final String body;

        FakeHttpResponse(int status, String body) {
            this.status = status;
            this.body = body;
        }

        @Override public int statusCode() { return status; }
        @Override public HttpRequest request() { return null; }
        @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (k, v) -> true); }
        @Override public String body() { return body; }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public java.net.URI uri() { return java.net.URI.create("https://graph.facebook.com"); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_2; }
    }
}
