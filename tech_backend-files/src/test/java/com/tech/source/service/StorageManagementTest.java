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
class StorageManagementTest {

    @Mock private InvStorageLocationRepository locationRepo;
    @Mock private InvLocationStockRepository locationStockRepo;
    @Mock private InvMaterialRepository materialRepo;
    @Mock private InvStockTransferRepository transferRepo;
    @Mock private InvStockMovementRepository movementRepo;
    @Mock private InvStockBatchRepository batchRepo;
    @Mock private BranchRepository branchRepo;

    private InventoryLedgerService ledgerService;
    private InventoryStorageService storageService;

    private Company companyA;
    private Company companyB;
    private Branch branchA1;
    private Branch branchA2;
    private Branch branchB1;

    @BeforeEach
    void setUp() {
        companyA = new Company("Billipop Kitchen", "Restaurant");
        companyA.setId(1L);
        companyB = new Company("Competitor Bistro", "Restaurant");
        companyB.setId(2L);

        branchA1 = new Branch();
        branchA1.setId(101L);
        branchA1.setName("Main Branch");
        branchA1.setCompany(companyA);

        branchA2 = new Branch();
        branchA2.setId(102L);
        branchA2.setName("Express Branch");
        branchA2.setCompany(companyA);

        branchB1 = new Branch();
        branchB1.setId(201L);
        branchB1.setName("Other Branch");
        branchB1.setCompany(companyB);

        ledgerService = new InventoryLedgerService(materialRepo, locationStockRepo, batchRepo, movementRepo);
        storageService = new InventoryStorageService(
                locationRepo, locationStockRepo, materialRepo, transferRepo, movementRepo, branchRepo, ledgerService);
    }

    @Test
    void supportsParentChildHierarchyAndBlocksCircularParent() {
        InvStorageLocation warehouse = loc(10L, companyA, branchA1, "Main Warehouse", "WAREHOUSE", "WH-01", "BLP-100");
        InvStorageLocation dryZone = loc(11L, companyA, branchA1, "Dry Storage", "ZONE", "DRY-01", "BLP-101");
        dryZone.setParentLocation(warehouse);

        when(branchRepo.findById(101L)).thenReturn(Optional.of(branchA1));
        when(locationRepo.findByCompanyOrderByNameAsc(companyA)).thenReturn(List.of(warehouse, dryZone));
        when(locationRepo.findById(11L)).thenReturn(Optional.of(dryZone));
        when(locationRepo.save(any(InvStorageLocation.class))).thenAnswer(inv -> {
            InvStorageLocation saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(12L);
            return saved;
        });

        InvStorageLocation rack = storageService.saveLocation(companyA, branchA1, null, Map.of(
                "name", "Rack A",
                "zoneType", "RACK",
                "locationCode", "RCK-A",
                "barcode", "BLP-102",
                "parentId", 11L,
                "branchId", 101L
        ));
        assertEquals(11L, rack.getParentId());
        assertEquals("RACK", rack.getZoneType());

        // Attempt to make warehouse's parent = dryZone (which has warehouse as parent) -> cycle!
        when(locationRepo.findById(10L)).thenReturn(Optional.of(warehouse));
        assertThrows(IllegalArgumentException.class, () -> storageService.saveLocation(companyA, branchA1, 10L, Map.of(
                "name", "Main Warehouse",
                "zoneType", "WAREHOUSE",
                "parentId", 11L
        )));
    }

    @Test
    void preventsDuplicateLocationCodeWithinBranchAndDuplicateBarcodeWithinCompany() {
        InvStorageLocation existing = loc(10L, companyA, branchA1, "Freezer 1", "FREEZER", "FRZ-01", "BLP-FRZ-01");
        when(branchRepo.findById(101L)).thenReturn(Optional.of(branchA1));
        when(locationRepo.findByCompanyOrderByNameAsc(companyA)).thenReturn(List.of(existing));

        assertThrows(IllegalArgumentException.class, () -> storageService.saveLocation(companyA, branchA1, null, Map.of(
                "name", "Freezer 2",
                "zoneType", "FREEZER",
                "locationCode", "frz-01",
                "branchId", 101L
        )));

        assertThrows(IllegalArgumentException.class, () -> storageService.saveLocation(companyA, branchA1, null, Map.of(
                "name", "Freezer 2",
                "zoneType", "FREEZER",
                "locationCode", "FRZ-02",
                "barcode", "blp-frz-01",
                "branchId", 101L
        )));
    }

    @Test
    void assignsExistingMaterialToMultipleLocationsWithoutDuplicatingMaterial() {
        InvStorageLocation loc1 = loc(10L, companyA, branchA1, "Dry Room", "ROOM", "DRY-1", null);
        InvStorageLocation loc2 = loc(11L, companyA, branchA1, "Kitchen Shelf", "SHELF", "SHF-1", null);
        InvMaterial tomato = mat(50L, companyA, "Tomato", "kg", "20", "40");

        when(locationRepo.findById(10L)).thenReturn(Optional.of(loc1));
        when(locationRepo.findById(11L)).thenReturn(Optional.of(loc2));
        when(materialRepo.findById(50L)).thenReturn(Optional.of(tomato));
        when(locationStockRepo.findByLocationAndMaterial(loc1, tomato)).thenReturn(Optional.empty());
        when(locationStockRepo.findByLocationAndMaterial(loc2, tomato)).thenReturn(Optional.empty());
        when(locationStockRepo.save(any(InvLocationStock.class))).thenAnswer(inv -> inv.getArgument(0));

        storageService.assignMaterialToLocation(companyA, branchA1, 10L, 50L);
        storageService.assignMaterialToLocation(companyA, branchA1, 11L, 50L);

        verify(locationStockRepo, times(2)).save(any(InvLocationStock.class));
        verify(materialRepo, never()).save(any(InvMaterial.class));
    }

    @Test
    void calculatesMultiLocationBalancesAndCapacityMetricsCorrectly() {
        InvStorageLocation loc1 = loc(10L, companyA, branchA1, "Chiller 1", "REFRIGERATOR", "CHL-1", null);
        loc1.setCapacityLimit(new BigDecimal("100"));
        loc1.setCapacityUnit("kg");
        InvStorageLocation loc2 = loc(11L, companyA, branchA1, "Shelf 1", "SHELF", "SHF-1", null);
        loc2.setCapacityLimit(new BigDecimal("50"));
        loc2.setCapacityUnit("kg");

        InvMaterial milk = mat(50L, companyA, "Milk", "litre", "100", "60");
        InvMaterial cheese = mat(51L, companyA, "Cheese", "kg", "90", "400");

        InvLocationStock s1 = stock(1L, companyA, branchA1, loc1, cheese, "85"); // 85/100 kg -> 85% NEAR_FULL
        InvLocationStock s2 = stock(2L, companyA, branchA1, loc1, milk, "10");   // unit mismatch!
        InvLocationStock s3 = stock(3L, companyA, branchA1, loc2, cheese, "5");  // 5/50 kg -> 10% NORMAL

        when(locationRepo.findByCompanyOrderByNameAsc(companyA)).thenReturn(List.of(loc1, loc2));
        when(locationStockRepo.findByCompany(companyA)).thenReturn(List.of(s1, s2, s3));
        when(branchRepo.findByCompany(companyA)).thenReturn(List.of(branchA1));

        Map<String, Object> dash = storageService.getDashboard(companyA, null, false);
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) dash.get("summary");
        assertEquals(2L, summary.get("totalLocations"));
        assertEquals(2, summary.get("totalMaterialsStored")); // Milk + Cheese distinct
        assertEquals(1L, summary.get("nearFullCount"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> locs = (List<Map<String, Object>>) dash.get("locations");
        Map<String, Object> chillerDto = locs.stream().filter(l -> l.get("id").equals(10L)).findFirst().orElseThrow();
        assertEquals("NEAR_FULL", chillerDto.get("capacityStatus"));
        assertEquals(true, chillerDto.get("unitMismatch"));
        assertEquals(0, new BigDecimal("85").compareTo((BigDecimal) chillerDto.get("usedCapacity")));
        assertEquals(0, new BigDecimal("15").compareTo((BigDecimal) chillerDto.get("availableCapacity")));
    }

    @Test
    void controlledTransferMovesStockBetweenLocationsAndPreventsDuplicates() {
        InvStorageLocation from = loc(10L, companyA, branchA1, "Main Store", "WAREHOUSE", "MS-1", null);
        InvStorageLocation to = loc(11L, companyA, branchA1, "Prep Fridge", "REFRIGERATOR", "PF-1", null);
        InvMaterial paneer = mat(50L, companyA, "Paneer", "kg", "20", "300");

        InvLocationStock fromStock = stock(1L, companyA, branchA1, from, paneer, "15");
        InvLocationStock toStock = stock(2L, companyA, branchA1, to, paneer, "2");
        InvStockBatch batch = new InvStockBatch();
        batch.setId(500L);
        batch.setCompany(companyA);
        batch.setLocation(from);
        batch.setMaterial(paneer);
        batch.setBatchNumber("B-1");
        batch.setUnitCost(new BigDecimal("300"));
        batch.setRemainingQty(new BigDecimal("15"));
        batch.setExpiryDate(LocalDate.now().plusDays(10));

        when(transferRepo.findByCompanyAndIdempotencyKey(companyA, "idem-123")).thenReturn(Optional.empty());
        when(locationRepo.findById(10L)).thenReturn(Optional.of(from));
        when(locationRepo.findById(11L)).thenReturn(Optional.of(to));
        when(materialRepo.findById(50L)).thenReturn(Optional.of(paneer));
        when(transferRepo.save(any(InvStockTransfer.class))).thenAnswer(inv -> {
            InvStockTransfer t = inv.getArgument(0);
            if (t.getId() == null) t.setId(77L);
            return t;
        });
        when(locationStockRepo.findByLocationAndMaterial(from, paneer)).thenReturn(Optional.of(fromStock));
        when(locationStockRepo.findByLocationAndMaterial(to, paneer)).thenReturn(Optional.of(toStock));
        when(batchRepo.findAvailableBatchesFefo(eq(companyA), eq(paneer), eq(from), any(BigDecimal.class))).thenReturn(List.of(batch));
        when(movementRepo.findByCompanyAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());

        Map<String, Object> result = storageService.transferStock(companyA, branchA1, Map.of(
                "fromLocationId", 10L,
                "toLocationId", 11L,
                "transferDate", "2026-12-04",
                "reason", "Kitchen Prep",
                "idempotencyKey", "idem-123",
                "items", List.of(Map.of("materialId", 50L, "quantity", "5"))
        ), "chef@billipop.com");

        assertEquals(0, new BigDecimal("10").compareTo(fromStock.getQuantity()));
        assertEquals(0, new BigDecimal("7").compareTo(toStock.getQuantity()));
        assertEquals("Kitchen Prep", result.get("reason"));
        verify(movementRepo, times(2)).save(any(InvStockMovement.class));

        // Duplicate submission with same idempotencyKey returns existing without touching stock again
        InvStockTransfer existingTransfer = new InvStockTransfer();
        existingTransfer.setId(77L);
        existingTransfer.setTransferNumber("TRF-77");
        existingTransfer.setFromLocation(from);
        existingTransfer.setToLocation(to);
        existingTransfer.setStatus("COMPLETED");
        existingTransfer.setIdempotencyKey("idem-123");
        when(transferRepo.findByCompanyAndIdempotencyKey(companyA, "idem-123")).thenReturn(Optional.of(existingTransfer));

        Map<String, Object> replay = storageService.transferStock(companyA, branchA1, Map.of(
                "fromLocationId", 10L,
                "toLocationId", 11L,
                "idempotencyKey", "idem-123",
                "items", List.of(Map.of("materialId", 50L, "quantity", "5"))
        ), "chef@billipop.com");
        assertEquals(true, replay.get("idempotentReplay"));
        assertEquals(0, new BigDecimal("10").compareTo(fromStock.getQuantity()));
    }

    @Test
    void rejectsInsufficientStockTransfer() {
        InvStorageLocation from = loc(10L, companyA, branchA1, "Main Store", "WAREHOUSE", "MS-1", null);
        InvStorageLocation to = loc(11L, companyA, branchA1, "Prep Fridge", "REFRIGERATOR", "PF-1", null);
        InvMaterial paneer = mat(50L, companyA, "Paneer", "kg", "3", "300");
        InvLocationStock fromStock = stock(1L, companyA, branchA1, from, paneer, "3");

        when(locationRepo.findById(10L)).thenReturn(Optional.of(from));
        when(locationRepo.findById(11L)).thenReturn(Optional.of(to));
        when(materialRepo.findById(50L)).thenReturn(Optional.of(paneer));
        when(transferRepo.save(any(InvStockTransfer.class))).thenAnswer(inv -> {
            InvStockTransfer t = inv.getArgument(0);
            t.setId(88L);
            return t;
        });
        when(locationStockRepo.findByLocationAndMaterial(from, paneer)).thenReturn(Optional.of(fromStock));

        assertThrows(IllegalStateException.class, () -> storageService.transferStock(companyA, branchA1, Map.of(
                "fromLocationId", 10L,
                "toLocationId", 11L,
                "items", List.of(Map.of("materialId", 50L, "quantity", "10"))
        ), "chef@billipop.com"));
    }

    @Test
    void enforcesBranchIsolationAndRejectsCrossCompanyAccess() {
        InvStorageLocation locA = loc(10L, companyA, branchA1, "A Store", "WAREHOUSE", "A-1", null);
        InvStorageLocation locA2 = loc(12L, companyA, branchA2, "A2 Store", "WAREHOUSE", "A-2", null);
        InvStorageLocation locB = loc(20L, companyB, branchB1, "B Store", "WAREHOUSE", "B-1", null);

        // Cross-company branch on save
        when(branchRepo.findById(201L)).thenReturn(Optional.of(branchB1));
        assertThrows(SecurityException.class, () -> storageService.saveLocation(companyA, branchA1, null, Map.of(
                "name", "Sneaky",
                "zoneType", "WAREHOUSE",
                "branchId", 201L
        )));

        // Cross-company location access
        when(locationRepo.findById(20L)).thenReturn(Optional.of(locB));
        assertThrows(SecurityException.class, () -> storageService.toggleLocationActive(companyA, 20L, false));
        assertThrows(SecurityException.class, () -> storageService.archiveLocation(companyA, 20L));
        assertThrows(SecurityException.class, () -> storageService.listLocationHistory(companyA, 20L));

        // Branch isolation during transfer when X-Branch-Id is branchA1 but toLocation is branchA2
        when(locationRepo.findById(10L)).thenReturn(Optional.of(locA));
        when(locationRepo.findById(12L)).thenReturn(Optional.of(locA2));
        assertThrows(SecurityException.class, () -> storageService.transferStock(companyA, branchA1, Map.of(
                "fromLocationId", 10L,
                "toLocationId", 12L,
                "items", List.of(Map.of("materialId", 50L, "quantity", "1"))
        ), "user"));
    }

    @Test
    void preventsArchivingLocationWithStockOrActiveChildren() {
        InvStorageLocation parent = loc(10L, companyA, branchA1, "Warehouse", "WAREHOUSE", "W-1", null);
        InvStorageLocation child = loc(11L, companyA, branchA1, "Rack 1", "RACK", "R-1", null);
        child.setParentLocation(parent);
        InvMaterial mat = mat(50L, companyA, "Rice", "kg", "10", "50");
        InvLocationStock nonZeroStock = stock(1L, companyA, branchA1, child, mat, "10");

        when(locationRepo.findById(11L)).thenReturn(Optional.of(child));
        when(locationStockRepo.findByCompanyAndLocation(companyA, child)).thenReturn(List.of(nonZeroStock));
        assertThrows(IllegalArgumentException.class, () -> storageService.archiveLocation(companyA, 11L));

        when(locationRepo.findById(10L)).thenReturn(Optional.of(parent));
        when(locationStockRepo.findByCompanyAndLocation(companyA, parent)).thenReturn(List.of());
        when(locationRepo.findByCompanyAndParentLocation(companyA, parent)).thenReturn(List.of(child));
        assertThrows(IllegalArgumentException.class, () -> storageService.archiveLocation(companyA, 10L));

        // Once stock is zero and no active children, archive succeeds
        InvStorageLocation emptyLeaf = loc(12L, companyA, branchA1, "Empty Shelf", "SHELF", "S-1", null);
        when(locationRepo.findById(12L)).thenReturn(Optional.of(emptyLeaf));
        when(locationStockRepo.findByCompanyAndLocation(companyA, emptyLeaf)).thenReturn(List.of());
        when(locationRepo.findByCompanyAndParentLocation(companyA, emptyLeaf)).thenReturn(List.of());
        when(locationRepo.save(any(InvStorageLocation.class))).thenAnswer(inv -> inv.getArgument(0));

        InvStorageLocation archived = storageService.archiveLocation(companyA, 12L);
        assertTrue(archived.getIsArchived());
        assertFalse(archived.getIsActive());
    }

    @Test
    void listsMovementHistoryAndLooksUpByBarcode() {
        InvStorageLocation loc1 = loc(10L, companyA, branchA1, "Freezer A", "FREEZER", "FRZ-A", "BLP-999");
        InvMaterial mat = mat(50L, companyA, "Butter", "kg", "10", "450");
        InvStockMovement m1 = new InvStockMovement();
        m1.setId(1L);
        m1.setCompany(companyA);
        m1.setBranch(branchA1);
        m1.setLocation(loc1);
        m1.setMaterial(mat);
        m1.setMovementType("TRANSFER_IN");
        m1.setQuantityDelta(new BigDecimal("5"));
        m1.setBalanceAfter(new BigDecimal("10"));
        m1.setCreatedBy("admin");

        when(locationRepo.findById(10L)).thenReturn(Optional.of(loc1));
        when(movementRepo.findTop100ByCompanyAndLocationOrderByCreatedAtDescIdDesc(companyA, loc1)).thenReturn(List.of(m1));

        List<Map<String, Object>> movs = storageService.listMovements(companyA, 10L, null, "TRANSFER_IN", null);
        assertEquals(1, movs.size());
        assertEquals("Butter", movs.get(0).get("materialName"));

        when(locationRepo.findByCompanyAndBarcodeIgnoreCaseAndIsArchivedFalse(companyA, "BLP-999"))
                .thenReturn(Optional.of(loc1));
        when(locationRepo.findByCompanyOrderByNameAsc(companyA)).thenReturn(List.of(loc1));
        when(locationStockRepo.findByCompany(companyA)).thenReturn(List.of());

        Map<String, Object> found = storageService.lookupByBarcode(companyA, "BLP-999");
        assertEquals("Freezer A", found.get("name"));
    }

    private InvStorageLocation loc(Long id, Company c, Branch b, String name, String type, String code, String barcode) {
        InvStorageLocation l = new InvStorageLocation();
        l.setId(id);
        l.setCompany(c);
        l.setBranch(b);
        l.setName(name);
        l.setZoneType(type);
        l.setLocationCode(code);
        l.setBarcode(barcode);
        l.setIsActive(true);
        l.setIsArchived(false);
        return l;
    }

    private InvMaterial mat(Long id, Company c, String name, String unit, String stock, String avgCost) {
        InvMaterial m = new InvMaterial();
        m.setId(id);
        m.setCompany(c);
        m.setName(name);
        m.setConsumptionUnit(unit);
        m.setPurchaseUnit(unit);
        m.setCurrentStock(new BigDecimal(stock));
        m.setAverageCost(new BigDecimal(avgCost));
        return m;
    }

    private InvLocationStock stock(Long id, Company c, Branch b, InvStorageLocation l, InvMaterial m, String qty) {
        InvLocationStock s = new InvLocationStock();
        s.setId(id);
        s.setCompany(c);
        s.setBranch(b);
        s.setLocation(l);
        s.setMaterial(m);
        s.setQuantity(new BigDecimal(qty));
        return s;
    }
}
