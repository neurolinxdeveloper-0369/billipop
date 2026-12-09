package com.tech.source;

import com.tech.source.controller.MenuController;
import com.tech.source.controller.PosController;
import com.tech.source.model.*;
import com.tech.source.repository.*;
import com.tech.source.service.InventoryRecipeProductionService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class ErpApiApplicationTests {

	@Autowired private MenuItemRepository menuItemRepository;
	@Autowired private CompanyRepository companyRepository;
	@Autowired private RoleRepository roleRepository;
	@Autowired private UserRepository userRepository;
	@Autowired private RolePrivilegeRepository rolePrivilegeRepository;
	@Autowired private MenuController menuController;
	@Autowired private DishCategoryRepository dishCategoryRepository;
	@Autowired private DishRepository dishRepository;
	@Autowired private InventoryRecipeProductionService recipeProductionService;
	@Autowired private com.tech.source.service.DishImageService dishImageService;
	@Autowired private com.tech.source.service.IngredientMappingService ingredientMappingService;
	@Autowired private com.tech.source.service.InventoryMaterialService inventoryMaterialService;
	@Autowired private com.tech.source.service.InventoryControlService inventoryControlService;
	@Autowired private InvMaterialRepository invMaterialRepository;
	@Autowired private JdbcTemplate jdbcTemplate;
	@Autowired private PosController posController;
	@Autowired private RestaurantTableRepository tableRepository;
	@Autowired private InvStorageLocationRepository locationRepository;
	@Autowired private InvRecipeRepository recipeRepository;
	@Autowired private EntityManager entityManager;
	@Autowired private RestaurantSettingsRepository restaurantSettingsRepository;
	@Autowired private InvPurchaseOrderRepository purchaseOrderRepository;
	@Autowired private com.tech.source.service.InventoryProcurementService procurementService;

	@Autowired private com.tech.source.controller.RegisterCloseController registerController;

	@Test
	void businessWeekIncludesMondayAndUsesOnlyPaidSales() {
		CustomerOrder monday = salesOrder("2026-11-22T18:30:00", "Completed", "Cash", "450.00");
		CustomerOrder wednesday = salesOrder("2026-11-24T18:30:00", "Paid", "UPI", "240.00");
		CustomerOrder unpaid = salesOrder("2026-11-24T18:30:00", "Parked", "Cash", "100.00");
		CustomerOrder refunded = salesOrder("2026-11-24T18:30:00", "Refunded", "Cash", "110.00");
		CustomerOrder unavailable = salesOrder("2026-11-24T18:30:00", "Paid", "Provider", "120.00");
		var week = SalesRules.week(List.of(monday, wednesday, unpaid, refunded, unavailable),
				java.time.LocalDate.parse("2026-11-25"));
		assertEquals(new BigDecimal("450.00"), week.get(0).get("amount"));
		assertEquals(new BigDecimal("240.00"), week.get(2).get("amount"));
		assertEquals(new BigDecimal("690.00"), week.stream().map(day -> (BigDecimal) day.get("amount"))
				.reduce(BigDecimal.ZERO, BigDecimal::add));
		assertEquals("UNPAID", unpaid.getSalesStatus());
		assertEquals("REFUNDED", refunded.getSalesStatus());
		assertEquals("UNAVAILABLE", unavailable.getSalesStatus());
	}

	private CustomerOrder salesOrder(String utc, String status, String payment, String amount) {
		CustomerOrder order = new CustomerOrder();
		order.setCreatedAt(java.time.LocalDateTime.parse(utc));
		order.setStatus(status);
		order.setPaymentMethod(payment);
		order.setTotalAmount(new BigDecimal(amount));
		return order;
	}

	@Test
	void concurrentRegisterCloseReturnsOnePersistedSnapshot() throws Exception {
		Company company = companyRepository.save(new Company("Concurrent Register", "Restaurant"));
		String email = "register-" + java.util.UUID.randomUUID() + "@verify.test";
		User cashier = new User(email, "secret");
		cashier.setCompany(company);
		cashier.setRole(roleRepository.save(new Role("Company Admin", company)));
		userRepository.save(cashier);
		var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		var ready = new java.util.concurrent.CountDownLatch(2);
		var start = new java.util.concurrent.CountDownLatch(1);
		try {
			authenticateCashier(email);
			var opened = registerController.mutate("open", null, "TILL-1", Map.of("openingCash", "100.00"));
			Object shiftId = ((Map<?, ?>) opened.get("shift")).get("id");
			java.util.function.Function<String, java.util.concurrent.Callable<Map<String, Object>>> terminal = counted -> () -> {
				authenticateCashier(email);
				try {
					ready.countDown();
					assertTrue(start.await(10, java.util.concurrent.TimeUnit.SECONDS));
					return registerController.mutate("close", null, "TILL-1", Map.of(
							"shiftId", shiftId, "actualCash", counted, "varianceReason", "Counted by cashier"));
				} finally {
					SecurityContextHolder.clearContext();
				}
			};
			var first = pool.submit(terminal.apply("99.00"));
			var second = pool.submit(terminal.apply("101.00"));
			assertTrue(ready.await(10, java.util.concurrent.TimeUnit.SECONDS));
			start.countDown();
			var close = first.get(30, java.util.concurrent.TimeUnit.SECONDS).get("closing");
			assertNotNull(close);
			assertEquals(close, second.get(30, java.util.concurrent.TimeUnit.SECONDS).get("closing"));
			var reloaded = registerController.view(null, "TILL-1");
			assertEquals(close, reloaded.get("closing"));
			assertEquals(List.of(close), reloaded.get("history"));
			assertNull(registerController.view(null, "TILL-2").get("closing"));
		} finally {
			SecurityContextHolder.clearContext();
			pool.shutdownNow();
		}
	}

	private void authenticateCashier(String email) {
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(email, null, List.of()));
	}

	@Test
	void contextLoads() {
	}

	@Test
	@Transactional
	void partialReceiptSaleWasteAndRefundKeepOneMovementPerAction() {
		Company company = companyRepository.save(new Company("POS Retry Kitchen", "Restaurant"));
		Role role = roleRepository.save(new Role("Company Admin", company));
		User cashier = new User("pos-retry@verify.test", "secret");
		cashier.setCompany(company);
		cashier.setRole(role);
		userRepository.save(cashier);
		RestaurantSettings settings = new RestaurantSettings();
		settings.setCompany(company);
		settings.setDefaultDiscount(new BigDecimal("10"));
		restaurantSettingsRepository.save(settings);

		RestaurantTable table = new RestaurantTable();
		table.setCompany(company);
		table.setTableName("T1");
		tableRepository.save(table);

		Dish dish = new Dish();
		dish.setCompany(company);
		dish.setName("Soup");
		dish.setPrice(new BigDecimal("10.01"));
		dishRepository.save(dish);

		InvStorageLocation location = new InvStorageLocation();
		location.setCompany(company);
		location.setName("Kitchen");
		locationRepository.save(location);

		InvMaterial material = new InvMaterial();
		material.setCompany(company);
		material.setName("Soup base");
		material.setDefaultLocation(location);
		material.setPurchaseUnit("kg");
		material.setConsumptionUnit("g");
		material.setConversionFactor(new BigDecimal("1000"));
		material = invMaterialRepository.save(material);
		InvVendor vendor = procurementService.saveVendor(company, null, Map.of("name", "Fixture supplier"));
		InvPurchaseOrder purchase = new InvPurchaseOrder();
		purchase.setCompany(company);
		purchase.setVendor(vendor);
		purchase.setPoNumber("PO-PHASE4");
		purchase.setStatus("APPROVED");
		InvPurchaseOrderItem line = new InvPurchaseOrderItem();
		line.setPurchaseOrder(purchase);
		line.setMaterial(material);
		line.setOrderedQty(new BigDecimal("2"));
		line.setUnitPrice(new BigDecimal("100"));
		line.setLineTotal(new BigDecimal("200"));
		purchase.getItems().add(line);
		purchase = purchaseOrderRepository.saveAndFlush(purchase);

		Map<String, Object> receipt = Map.of("vendorId", vendor.getId(), "locationId", location.getId(),
				"purchaseOrderId", purchase.getId(), "idempotencyKey", "fixture-partial-grn",
				"items", List.of(Map.of("materialId", material.getId(), "receivedQty", "1.25",
						"acceptedQty", "1", "rejectedQty", "0.25", "unitCost", "100", "batchNumber", "fixture-batch")));
		var received = procurementService.receiveGoods(company, null, receipt, cashier.getEmail());
		var receiptRetry = procurementService.receiveGoods(company, null, receipt, cashier.getEmail());
		assertEquals(received.get("id"), receiptRetry.get("id"));
		assertEquals(true, receiptRetry.get("idempotentReplay"));
		assertEquals("PARTIALLY_RECEIVED", purchase.getStatus());
		assertEquals(0, BigDecimal.ONE.compareTo(purchase.getItems().get(0).getReceivedQty()));
		assertEquals(0, new BigDecimal("1000").compareTo(material.getCurrentStock()));

		InvRecipe recipe = new InvRecipe();
		recipe.setCompany(company);
		recipe.setDish(dish);
		InvRecipeItem ingredient = new InvRecipeItem();
		ingredient.setRecipe(recipe);
		ingredient.setMaterial(material);
		ingredient.setQuantity(new BigDecimal("100"));
		ingredient.setUnit("g");
		recipe.getItems().add(ingredient);
		recipeRepository.saveAndFlush(recipe);

		var previousContext = SecurityContextHolder.getContext();
		var previousRequest = RequestContextHolder.getRequestAttributes();
		var context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(new UsernamePasswordAuthenticationToken(cashier.getEmail(), null, List.of()));
		SecurityContextHolder.setContext(context);
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
		try {
			String number = "ORD-PHASE2-RETRY";
			Map<String, Object> park = Map.of(
					"orderNumber", number, "tableId", table.getId(), "status", "Parked",
					"items", List.of(Map.of("dishId", dish.getId(), "quantity", 1)));
			assertEquals(200, posController.createOrder(park).getStatusCode().value());
			assertEquals("Occupied", table.getStatus());

			Map<String, Object> settle = Map.of(
					"orderNumber", number, "tableId", table.getId(), "status", "Completed",
					"items", List.of(Map.of("dishId", dish.getId(), "quantity", 2)),
					"totalAmount", "0.01", "taxApplied", "0", "discountApplied", "99",
					"expectedTotal", "18.92", "paymentMethod", "Split",
					"tenders", List.of(Map.of("method", "Cash", "amount", "10.00"),
							Map.of("method", "UPI", "amount", "8.92")));
			var first = posController.createOrder(settle);
			assertEquals(200, first.getStatusCode().value(), String.valueOf(first.getBody()));
			var retry = posController.createOrder(settle);
			assertEquals(200, retry.getStatusCode().value());
			assertEquals(first.getBody(), retry.getBody());
			assertEquals(409, posController.createOrder(park).getStatusCode().value());
			assertEquals("Free", table.getStatus());

			entityManager.flush();
			Long orderId = jdbcTemplate.queryForObject(
					"SELECT id FROM customer_orders WHERE order_number = ?", Long.class, number);
			assertEquals("Pending", jdbcTemplate.queryForObject(
					"SELECT kitchen_status FROM customer_orders WHERE id = ?", String.class, orderId));
			assertEquals(new BigDecimal("18.92"), jdbcTemplate.queryForObject(
					"SELECT total_amount FROM customer_orders WHERE id = ?", BigDecimal.class, orderId));
			assertEquals(new BigDecimal("2.00"), jdbcTemplate.queryForObject(
					"SELECT discount_applied FROM customer_orders WHERE id = ?", BigDecimal.class, orderId));
			assertEquals(new BigDecimal("0.90"), jdbcTemplate.queryForObject(
					"SELECT tax_applied FROM customer_orders WHERE id = ?", BigDecimal.class, orderId));
			assertEquals(2, jdbcTemplate.queryForObject(
					"SELECT quantity FROM order_items WHERE order_id = ?", Integer.class, orderId));
			assertEquals(2, jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM payment_transactions WHERE order_id = ? AND status = 'RECORDED_MANUALLY'",
					Integer.class, orderId));
			assertEquals(1, jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM inv_stock_movements WHERE reference_id = ? AND movement_type = 'POS_SALE_DEDUCTION'",
					Integer.class, orderId));
			assertEquals(0, new BigDecimal("800").compareTo(material.getCurrentStock()));
			assertMovement(company, material, "GOODS_RECEIPT", "1000");
			assertMovement(company, material, "POS_SALE_DEDUCTION", "-200");

			assertEquals(409, posController.updateKitchenStatus(orderId,
					Map.of("kitchenStatus", "Preparing", "expectedRevision", 0)).getStatusCode().value());
			var acknowledged = posController.updateKitchenStatus(orderId, Map.of("kitchenStatus", "Preparing", "expectedRevision", 1));
			assertEquals(200, acknowledged.getStatusCode().value(), String.valueOf(acknowledged.getBody()));
			assertEquals(200, posController.updateKitchenStatus(orderId,
					Map.of("kitchenStatus", "Preparing", "expectedRevision", 1)).getStatusCode().value());
			assertEquals(409, posController.updateKitchenStatus(orderId,
					Map.of("kitchenStatus", "Ready", "expectedRevision", 1)).getStatusCode().value());
			assertEquals(2, ((CustomerOrder) acknowledged.getBody()).getKitchenRevision());

			Map<String, Object> waste = Map.of("materialId", material.getId(), "locationId", location.getId(),
					"quantity", "50", "reason", "SPOILAGE", "idempotencyKey", "fixture-waste");
			var recordedWaste = inventoryControlService.recordWaste(company, null, waste, cashier.getEmail());
			assertEquals(recordedWaste, inventoryControlService.recordWaste(company, null, waste, cashier.getEmail()));
			assertEquals(0, new BigDecimal("750").compareTo(material.getCurrentStock()));
			assertMovement(company, material, "WASTE", "-50");

			var refund = posController.refundOrder(orderId, Map.of("reason", "Returned before service"));
			assertEquals(200, refund.getStatusCode().value(), String.valueOf(refund.getBody()));
			assertEquals(200, posController.refundOrder(orderId, Map.of("reason", "Returned before service")).getStatusCode().value());
			entityManager.flush();
			assertEquals("Refunded", jdbcTemplate.queryForObject(
					"SELECT status FROM customer_orders WHERE id = ?", String.class, orderId));
			assertMovement(company, material, "POS_ORDER_REVERSAL", "200");
			assertEquals(0, new BigDecimal("950").compareTo(material.getCurrentStock()));
			assertEquals(1, jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM inv_audit_logs WHERE entity_id = ? AND action = 'MANUAL_REFUND_RECORDED'",
					Integer.class, orderId));
			assertEquals(2, jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM payment_transactions WHERE order_id = ? AND status = 'MANUAL_REFUND_RECORDED'",
					Integer.class, orderId));
		} finally {
			SecurityContextHolder.setContext(previousContext);
			RequestContextHolder.setRequestAttributes(previousRequest);
		}
	}

	private void assertMovement(Company company, InvMaterial material, String type, String expectedQuantity) {
		entityManager.flush();
		List<BigDecimal> quantities = jdbcTemplate.queryForList(
				"SELECT quantity_delta FROM inv_stock_movements WHERE company_id = ? AND material_id = ? AND movement_type = ?",
				BigDecimal.class, company.getId(), material.getId(), type);
		assertEquals(1, quantities.size(), type);
		assertEquals(0, new BigDecimal(expectedQuantity).compareTo(quantities.get(0)), type);
	}

	@Test
	@Transactional
	@SuppressWarnings("unchecked")
	void postgresSeedsAndReturnsAllSevenInventoryModulesInOrder() {
		MenuItem invParent = menuItemRepository.findByName("Inventory").orElse(null);
		assertNotNull(invParent, "Inventory parent menu must exist");
		assertEquals("#", invParent.getFrontendRoute());
		assertTrue(invParent.getIsMasterEnabled());

		List<String> expectedRoutes = DataInitializer.INVENTORY_ROUTES;
		List<MenuItem> seededChildren = menuItemRepository.findAll().stream()
				.filter(m -> m.getFrontendRoute() != null && expectedRoutes.contains(m.getFrontendRoute()))
				.toList();
		assertEquals(7, seededChildren.size(), "Exactly 7 unique Inventory submodules must be seeded");
		assertTrue(seededChildren.stream().allMatch(m -> Boolean.TRUE.equals(m.getIsMasterEnabled())));
		assertTrue(seededChildren.stream().allMatch(m -> invParent.getId().equals(m.getParentId())));

		Company company = companyRepository.save(new Company("CI Verify Kitchen", "Restaurant"));
		Role adminRole = roleRepository.save(new Role("Company Admin", company));
		User adminUser = new User("ci-admin@verify.test", "secret");
		adminUser.setCompany(company);
		adminUser.setRole(adminRole);
		userRepository.save(adminUser);

		// Seed only Menu Management initially to simulate existing partial DB state
		MenuItem menuMgmt = seededChildren.stream()
				.filter(m -> "/res-inventory".equals(m.getFrontendRoute()))
				.findFirst()
				.orElseThrow();
		rolePrivilegeRepository.save(new RolePrivilege(adminRole, menuMgmt, true, true, true));

		ResponseEntity<?> res = menuController.getMyMenus("ci-admin@verify.test");
		assertEquals(200, res.getStatusCode().value());
		List<Map<String, Object>> menus = (List<Map<String, Object>>) res.getBody();
		assertNotNull(menus);
		assertEquals(List.of(
				"Menu Management",
				"Raw Materials",
				"Storage Management",
				"Recipes & Production",
				"Vendors & Procurement",
				"Waste Management",
				"Inventory Reports"
		), menus.stream().filter(m -> !"#".equals(m.get("route"))).map(m -> (String) m.get("name")).toList());
	}

	@Test
	@Transactional
	void postgresSupportsNullableRecipeItemsDemoGenerationAndByteaDishImages() throws Exception {
		// Verify PostgreSQL columns were cleanly aligned by DataInitializer
		String matNullable = jdbcTemplate.queryForObject(
				"SELECT is_nullable FROM information_schema.columns WHERE table_name='inv_recipe_items' AND column_name='material_id'",
				String.class);
		assertEquals("YES", matNullable, "inv_recipe_items.material_id must be nullable for unmapped demo drafts");

		String bytesType = jdbcTemplate.queryForObject(
				"SELECT data_type FROM information_schema.columns WHERE table_name='dish_image_assets' AND column_name='image_bytes'",
				String.class);
		assertEquals("bytea", bytesType, "dish_image_assets.image_bytes must be PostgreSQL bytea (not oid)");

		Company company = companyRepository.save(new Company("PG Recipe & Photo Resto", "Restaurant"));
		DishCategory cat = new DishCategory();
		cat.setCompany(company);
		cat.setName("Main Course");
		cat = dishCategoryRepository.save(cat);

		Dish fries = new Dish();
		fries.setCompany(company);
		fries.setCategory(cat);
		fries.setName("Crispy French Fries");
		fries.setPrice(new BigDecimal("140.00"));
		fries = dishRepository.save(fries);

		// 1. Verify startup cleanup left zero active demo overlays or unapproved demo recipe drafts in PostgreSQL
		Integer activeDemoMats = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM inv_materials WHERE demo_mode_enabled = TRUE OR demo_stock_qty IS NOT NULL",
				Integer.class);
		assertEquals(0, activeDemoMats);

		// 2. Manual draft save with unmapped material_id=NULL must succeed in real PostgreSQL
		Map<String, Object> draft = recipeProductionService.saveRecipe(company, null, Map.of(
				"dishId", fries.getId(),
				"yieldQuantity", "1",
				"yieldUnit", "portions",
				"recipeStatus", "ESTIMATED_NEEDS_CONFIRMATION",
				"isDemoEstimate", false,
				"items", List.of(Map.of("ingredientName", "Test Potato", "quantity", "200", "unit", "g"))
		), "ci-manager@verify.test");
		assertEquals("ESTIMATED_NEEDS_CONFIRMATION", draft.get("approvalStatus"));
		assertEquals(Boolean.FALSE, draft.get("isDemoEstimate"));

		// 3. Dish image upload & history snapshot must persist cleanly in PostgreSQL BYTEA
		BufferedImage img = new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.ORANGE);
		g.fillRect(0, 0, 80, 80);
		g.dispose();
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "jpg", baos);
		MockMultipartFile jpg = new MockMultipartFile("file", "fries.jpg", "image/jpeg", baos.toByteArray());
		Map<String, Object> uploaded = dishImageService.uploadDishImage(company, fries.getId(), jpg, "ci-manager@verify.test");
		assertEquals("OWNER_UPLOADED", uploaded.get("imageSource"));
		assertEquals("VERIFIED", uploaded.get("verificationStatus"));

		// 4. Verify new PostgreSQL columns exist and auto raw material creation + recipe mapping + reorder config work cleanly
		Integer newCols = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM information_schema.columns WHERE " +
						"(table_name='inv_materials' AND column_name='ingredient_aliases') OR " +
						"(table_name='inv_recipe_items' AND column_name='mapping_status') OR " +
						"(table_name='inv_purchase_orders' AND column_name='calculation_summary') OR " +
						"(table_name='inv_goods_receipt_items' AND column_name='accepted_qty')",
				Integer.class);
		assertEquals(4, newCols);

		Map<String, Object> syncRes = ingredientMappingService.syncExtractedIngredientsToRawMaterials(
				company, null, Map.of("idempotencyKey", "pg-sync-1"), "ci-owner@verify.test");
		assertEquals(1, syncRes.get("createdMaterialsCount"));
		assertEquals(1, syncRes.get("linkedRecipeItemsCount"));

		List<InvMaterial> createdMats = invMaterialRepository.findByCompanyOrderByNameAsc(company);
		assertEquals(1, createdMats.size());
		InvMaterial createdPotato = createdMats.get(0);
		assertEquals(0, BigDecimal.ZERO.compareTo(createdPotato.getCurrentStock()));

		Map<String, Object> configured = inventoryMaterialService.configureReorderLimits(
				company, null, createdPotato.getId(),
				Map.of("minimumStock", "5000", "reorderLevel", "10000", "targetStock", "50000"),
				"ci-owner@verify.test", "Owner");
		assertEquals("OUT_OF_STOCK", configured.get("stockStatus"));
		assertTrue(new BigDecimal("50").compareTo((BigDecimal) configured.get("suggestedPurchaseQty")) == 0);

		// 5. Verify PostgreSQL demo overlay columns + reversible overlay without mutating currentStock
		Integer demoCols = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM information_schema.columns WHERE table_name='inv_materials' AND column_name IN " +
						"('demo_mode_enabled','demo_stock_qty','demo_reorder_level','demo_target_stock','demo_unit_price')",
				Integer.class);
		assertEquals(5, demoCols);

		Map<String, Object> pgSummary = inventoryControlService.getAlertsAndReportSummary(company, true);
		assertEquals(1L, pgSummary.get("outOfStockCount"));
		assertEquals(1, pgSummary.get("suggestionCount"));

		inventoryMaterialService.clearDemoInventoryForCompany(company, null, "ci-owner@verify.test");
		assertEquals(0, BigDecimal.ZERO.compareTo(invMaterialRepository.findByCompanyOrderByNameAsc(company).get(0).getCurrentStock()));
	}

}
