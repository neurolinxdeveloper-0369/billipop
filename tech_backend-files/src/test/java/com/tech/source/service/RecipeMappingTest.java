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
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecipeMappingTest {

    @Mock private InvRecipeRepository recipeRepo;
    @Mock private InvProductionBatchRepository productionRepo;
    @Mock private DishRepository dishRepo;
    @Mock private InvMaterialRepository materialRepo;
    @Mock private InvStorageLocationRepository locationRepo;
    @Mock private InvLocationStockRepository locationStockRepo;
    @Mock private InvStockBatchRepository batchRepo;
    @Mock private InvStockMovementRepository movementRepo;

    private InventoryLedgerService ledgerService;
    private InventoryRecipeProductionService service;

    private Company companyA;
    private Company companyB;
    private Branch branchA1;

    @BeforeEach
    void setUp() {
        companyA = new Company("Billipop Kitchen", "Restaurant");
        companyA.setId(1L);
        companyB = new Company("Other Bistro", "Restaurant");
        companyB.setId(2L);
        branchA1 = new Branch();
        branchA1.setId(101L);
        branchA1.setCompany(companyA);

        ledgerService = new InventoryLedgerService(materialRepo, locationStockRepo, batchRepo, movementRepo);
        service = new InventoryRecipeProductionService(
                recipeRepo, productionRepo, dishRepo, materialRepo, locationRepo, ledgerService);
        ReflectionTestUtils.setField(service, "movementRepository", movementRepo);
    }

    @Test
    void dishCatalogLoadsAllDishesDynamicallyWithMappedAndUnmappedStatuses() {
        Dish tikka = dish(10L, companyA, "Chicken Tikka", "Starters", "280.00");
        Dish biryani = dish(11L, companyA, "Hyderabad Chicken Dum Biryani", "Biryani", "340.00");
        InvMaterial chicken = mat(50L, companyA, "Chicken Boneless", "kg", "20", "400");

        InvRecipe mappedRecipe = new InvRecipe();
        mappedRecipe.setId(100L);
        mappedRecipe.setCompany(companyA);
        mappedRecipe.setDish(tikka);
        mappedRecipe.setYieldQuantity(BigDecimal.ONE);
        mappedRecipe.setIsActive(true);
        InvRecipeItem item = new InvRecipeItem();
        item.setId(1L);
        item.setRecipe(mappedRecipe);
        item.setMaterial(chicken);
        item.setQuantity(new BigDecimal("250"));
        item.setQuantityPerServing(new BigDecimal("250"));
        item.setUnit("g"); // 250g = 0.25kg -> ₹100.00
        item.setPrepLossPercent(BigDecimal.ZERO);
        mappedRecipe.getItems().add(item);

        when(dishRepo.findByCompany(companyA)).thenReturn(List.of(tikka, biryani));
        when(recipeRepo.findByCompanyOrderByUpdatedAtDesc(companyA)).thenReturn(List.of(mappedRecipe));

        List<Map<String, Object>> catalog = service.listDishCatalog(companyA);
        assertEquals(2, catalog.size());

        Map<String, Object> tikkaRow = catalog.stream().filter(d -> d.get("dishId").equals(10L)).findFirst().orElseThrow();
        assertEquals("Mapped", tikkaRow.get("recipeStatus"));
        assertEquals(1, tikkaRow.get("linkedIngredientsCount"));
        assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) tikkaRow.get("totalRecipeCost")));
        assertEquals(0, new BigDecimal("180.00").compareTo((BigDecimal) tikkaRow.get("grossProfit")));

        Map<String, Object> biryaniRow = catalog.stream().filter(d -> d.get("dishId").equals(11L)).findFirst().orElseThrow();
        assertEquals("Not Mapped", biryaniRow.get("recipeStatus"));
        assertEquals(0, biryaniRow.get("linkedIngredientsCount"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) biryaniRow.get("totalRecipeCost")));
    }

    @Test
    void saveAndEditRecipeWithUnitConversionPrepLossAndIngredientRemovalDoesNotDeductStockOrChangePrice() {
        Dish chicken65 = dish(12L, companyA, "Chicken 65", "Starters", "260.00");
        InvMaterial chicken = mat(50L, companyA, "Chicken", "kg", "20", "400");
        InvMaterial oil = mat(51L, companyA, "Cooking Oil", "litre", "15", "160");

        when(dishRepo.findById(12L)).thenReturn(Optional.of(chicken65));
        when(recipeRepo.findByCompanyAndDish(companyA, chicken65)).thenReturn(Optional.empty());
        when(materialRepo.findByIdAndCompany(50L, companyA)).thenReturn(Optional.of(chicken));
        when(materialRepo.findByIdAndCompany(51L, companyA)).thenReturn(Optional.of(oil));
        when(recipeRepo.save(any(InvRecipe.class))).thenAnswer(inv -> {
            InvRecipe r = inv.getArgument(0);
            if (r.getId() == null) r.setId(200L);
            return r;
        });

        // Create recipe with 2 ingredients: 500g chicken (+10% loss = 0.55kg = ₹220) + 100ml oil (= 0.1L = ₹16), yield 2 -> ₹236 total, ₹118/serving
        Map<String, Object> saved = service.saveRecipe(companyA, branchA1, Map.of(
                "dishId", 12L,
                "yieldQuantity", "2",
                "items", List.of(
                        Map.of("materialId", 50L, "quantity", "500", "unit", "g", "prepLossPercent", "10", "preparationNotes", "Cut cubes"),
                        Map.of("materialId", 51L, "quantity", "100", "unit", "ml", "prepLossPercent", "0")
                )
        ));

        assertEquals(0, new BigDecimal("236.00").compareTo((BigDecimal) saved.get("totalRecipeCost")));
        assertEquals(0, new BigDecimal("118.00").compareTo((BigDecimal) saved.get("costPerServing")));
        assertEquals(0, new BigDecimal("142.00").compareTo((BigDecimal) saved.get("grossProfit")));
        // Selling price unchanged, zero stock movements created
        assertEquals(0, new BigDecimal("260.00").compareTo(chicken65.getPrice()));
        verifyNoInteractions(movementRepo, batchRepo, locationStockRepo);

        // Edit recipe removing oil
        InvRecipe existing = new InvRecipe();
        existing.setId(200L);
        existing.setCompany(companyA);
        existing.setDish(chicken65);
        when(recipeRepo.findByCompanyAndDish(companyA, chicken65)).thenReturn(Optional.of(existing));

        Map<String, Object> updated = service.saveRecipe(companyA, branchA1, Map.of(
                "dishId", 12L,
                "yieldQuantity", "2",
                "items", List.of(
                        Map.of("materialId", 50L, "quantity", "500", "unit", "g", "prepLossPercent", "0")
                )
        ));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> updatedItems = (List<Map<String, Object>>) updated.get("items");
        assertEquals(1, updatedItems.size());
        assertEquals(0, new BigDecimal("200.00").compareTo((BigDecimal) updated.get("totalRecipeCost")));
    }

    @Test
    void productionAndPosSaleDeductConvertedStockWithIdempotency() {
        InvStorageLocation kitchen = new InvStorageLocation();
        kitchen.setId(30L);
        kitchen.setCompany(companyA);
        kitchen.setName("Main Kitchen");

        InvMaterial chicken = mat(50L, companyA, "Chicken", "kg", "10", "400");
        chicken.setDefaultLocation(kitchen);

        Dish muttonFry = dish(15L, companyA, "Mutton Pepper Fry", "Starters", "360.00");
        InvRecipe recipe = new InvRecipe();
        recipe.setId(300L);
        recipe.setCompany(companyA);
        recipe.setDish(muttonFry);
        recipe.setYieldQuantity(BigDecimal.ONE);
        recipe.setIsActive(true);

        InvRecipeItem rItem = new InvRecipeItem();
        rItem.setRecipe(recipe);
        rItem.setMaterial(chicken);
        rItem.setQuantity(new BigDecimal("200"));
        rItem.setQuantityPerServing(new BigDecimal("200"));
        rItem.setUnit("g"); // 200g = 0.2kg per serving
        rItem.setPrepLossPercent(new BigDecimal("10")); // +10% = 0.22kg per serving
        recipe.getItems().add(rItem);

        InvLocationStock locStock = new InvLocationStock();
        locStock.setCompany(companyA);
        locStock.setLocation(kitchen);
        locStock.setMaterial(chicken);
        locStock.setQuantity(new BigDecimal("10"));

        InvStockBatch batch = new InvStockBatch();
        batch.setCompany(companyA);
        batch.setLocation(kitchen);
        batch.setMaterial(chicken);
        batch.setBatchNumber("B-100");
        batch.setUnitCost(new BigDecimal("400"));
        batch.setRemainingQty(new BigDecimal("10"));
        batch.setExpiryDate(LocalDate.now().plusDays(5));

        when(recipeRepo.findByCompanyAndDish(companyA, muttonFry)).thenReturn(Optional.of(recipe));
        when(locationStockRepo.findByLocationAndMaterial(kitchen, chicken)).thenReturn(Optional.of(locStock));
        when(batchRepo.findAvailableBatchesFefo(eq(companyA), eq(chicken), eq(kitchen), any(BigDecimal.class))).thenReturn(List.of(batch));
        when(movementRepo.findByCompanyAndIdempotencyKey(companyA, "POS-ORD-500-DISH-15-MAT-50"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new InvStockMovement()));

        CustomerOrder order = new CustomerOrder();
        order.setId(500L);
        order.setOrderNumber("ORD-500");
        order.setCompany(companyA);
        order.setStatus("Completed");
        OrderItem oItem = new OrderItem();
        oItem.setDish(muttonFry);
        oItem.setQuantity(2); // 2 servings * 0.22kg = 0.44kg deducted
        order.setItems(List.of(oItem));

        service.deductForSoldOrder(order, "cashier@billipop.com");
        assertEquals(0, new BigDecimal("9.5600").compareTo(locStock.getQuantity()));

        // Re-running for same completed order is idempotent (no second deduction)
        service.deductForSoldOrder(order, "cashier@billipop.com");
        assertEquals(0, new BigDecimal("9.5600").compareTo(locStock.getQuantity()));
        verify(movementRepo, times(1)).save(any(InvStockMovement.class));
    }

    @Test
    void rejectsCrossCompanyDishRecipeMapping() {
        Dish foreignDish = dish(99L, companyB, "Foreign Dish", "Mains", "200.00");
        when(dishRepo.findById(99L)).thenReturn(Optional.of(foreignDish));

        assertThrows(SecurityException.class, () -> service.saveRecipe(companyA, branchA1, Map.of(
                "dishId", 99L,
                "yieldQuantity", "1",
                "items", List.of(Map.of("materialId", 50L, "quantity", "100", "unit", "g"))
        )));
    }

    private Dish dish(Long id, Company c, String name, String catName, String price) {
        Dish d = new Dish();
        d.setId(id);
        d.setCompany(c);
        d.setName(name);
        d.setPrice(new BigDecimal(price));
        d.setIsAvailable(true);
        DishCategory cat = new DishCategory();
        cat.setName(catName);
        d.setCategory(cat);
        return d;
    }

    private InvMaterial mat(Long id, Company c, String name, String unit, String stock, String avgCost) {
        InvMaterial m = new InvMaterial();
        m.setId(id);
        m.setCompany(c);
        m.setName(name);
        m.setConsumptionUnit(unit);
        m.setPurchaseUnit(unit);
        m.setConversionFactor(BigDecimal.ONE);
        m.setCurrentStock(new BigDecimal(stock));
        m.setAverageCost(new BigDecimal(avgCost));
        return m;
    }
}
