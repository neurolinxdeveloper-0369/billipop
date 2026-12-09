package com.tech.source;

import com.tech.source.controller.MenuController;
import com.tech.source.model.*;
import com.tech.source.repository.*;
import com.tech.source.service.InventoryRecipeProductionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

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

	@Test
	void contextLoads() {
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
