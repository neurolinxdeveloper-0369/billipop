package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class InventoryStorageService {

    private final InvStorageLocationRepository locationRepository;
    private final InvLocationStockRepository locationStockRepository;
    private final InvMaterialRepository materialRepository;
    private final InvStockTransferRepository transferRepository;
    private final InvStockMovementRepository movementRepository;
    private final BranchRepository branchRepository;
    private final InventoryLedgerService ledgerService;

    public InventoryStorageService(
            InvStorageLocationRepository locationRepository,
            InvLocationStockRepository locationStockRepository,
            InvMaterialRepository materialRepository,
            InvStockTransferRepository transferRepository,
            InvStockMovementRepository movementRepository,
            BranchRepository branchRepository,
            InventoryLedgerService ledgerService) {
        this.locationRepository = locationRepository;
        this.locationStockRepository = locationStockRepository;
        this.materialRepository = materialRepository;
        this.transferRepository = transferRepository;
        this.movementRepository = movementRepository;
        this.branchRepository = branchRepository;
        this.ledgerService = ledgerService;
    }

    public List<Map<String, Object>> listLocations(Company company) {
        return listLocations(company, null, false);
    }

    public List<Map<String, Object>> listLocations(Company company, Long branchIdFilter, boolean includeArchived) {
        if (branchIdFilter != null) {
            requireCompanyBranch(company, branchIdFilter);
        }

        List<InvStorageLocation> allLocations = locationRepository.findByCompanyOrderByNameAsc(company);
        List<InvLocationStock> allStocks = locationStockRepository.findByCompany(company);

        Map<Long, InvStorageLocation> locById = new HashMap<>();
        Map<Long, Long> childCountByParent = new HashMap<>();
        for (InvStorageLocation l : allLocations) {
            locById.put(l.getId(), l);
            if (!Boolean.TRUE.equals(l.getIsArchived()) && l.getParentLocation() != null) {
                childCountByParent.merge(l.getParentLocation().getId(), 1L, Long::sum);
            }
        }

        Map<Long, List<Map<String, Object>>> stockByLoc = new HashMap<>();
        Map<Long, BigDecimal> totalQtyByLoc = new HashMap<>();
        Map<Long, BigDecimal> totalValByLoc = new HashMap<>();
        Map<Long, List<InvLocationStock>> rawStocksByLoc = new HashMap<>();

        for (InvLocationStock ls : allStocks) {
            Long locId = ls.getLocation().getId();
            BigDecimal qty = ls.getQuantity() != null ? ls.getQuantity() : BigDecimal.ZERO;
            BigDecimal avgCost = ls.getMaterial().getAverageCost() != null ? ls.getMaterial().getAverageCost() : BigDecimal.ZERO;
            BigDecimal valuation = qty.multiply(avgCost);

            rawStocksByLoc.computeIfAbsent(locId, k -> new ArrayList<>()).add(ls);
            totalQtyByLoc.merge(locId, qty, BigDecimal::add);
            totalValByLoc.merge(locId, valuation, BigDecimal::add);

            Map<String, Object> stockDto = new LinkedHashMap<>();
            stockDto.put("materialId", ls.getMaterial().getId());
            stockDto.put("materialName", ls.getMaterial().getName());
            stockDto.put("sku", ls.getMaterial().getSku());
            stockDto.put("consumptionUnit", ls.getMaterial().getConsumptionUnit());
            stockDto.put("quantity", qty);
            stockDto.put("valuation", valuation);
            stockByLoc.computeIfAbsent(locId, k -> new ArrayList<>()).add(stockDto);
        }

        return allLocations.stream()
                .filter(loc -> includeArchived || !Boolean.TRUE.equals(loc.getIsArchived()))
                .filter(loc -> branchIdFilter == null || (loc.getBranchId() != null && loc.getBranchId().equals(branchIdFilter)))
                .map(loc -> toLocationDto(
                        loc,
                        locById,
                        childCountByParent.getOrDefault(loc.getId(), 0L),
                        stockByLoc.getOrDefault(loc.getId(), List.of()),
                        rawStocksByLoc.getOrDefault(loc.getId(), List.of()),
                        totalQtyByLoc.getOrDefault(loc.getId(), BigDecimal.ZERO),
                        totalValByLoc.getOrDefault(loc.getId(), BigDecimal.ZERO)))
                .toList();
    }

    public Map<String, Object> getDashboard(Company company, Long branchIdFilter, boolean includeArchived) {
        List<Map<String, Object>> locations = listLocations(company, branchIdFilter, includeArchived);
        long totalLocations = locations.stream().filter(l -> !Boolean.TRUE.equals(l.get("isArchived"))).count();
        long activeLocations = locations.stream()
                .filter(l -> !Boolean.TRUE.equals(l.get("isArchived")) && Boolean.TRUE.equals(l.get("isActive")))
                .count();

        Set<Long> storedMaterialIds = new HashSet<>();
        BigDecimal totalValuation = BigDecimal.ZERO;
        BigDecimal utilSum = BigDecimal.ZERO;
        int utilCount = 0;
        long nearFullCount = 0;

        for (Map<String, Object> loc : locations) {
            if (Boolean.TRUE.equals(loc.get("isArchived"))) {
                continue;
            }
            Object valObj = loc.get("totalValuation");
            if (valObj instanceof BigDecimal bd) {
                totalValuation = totalValuation.add(bd);
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> stocks = (List<Map<String, Object>>) loc.get("stocks");
            if (stocks != null) {
                for (Map<String, Object> s : stocks) {
                    BigDecimal q = (BigDecimal) s.get("quantity");
                    if (q != null && q.compareTo(BigDecimal.ZERO) > 0) {
                        storedMaterialIds.add(((Number) s.get("materialId")).longValue());
                    }
                }
            }
            Object pctObj = loc.get("utilizationPct");
            if (pctObj instanceof BigDecimal pct) {
                utilSum = utilSum.add(pct);
                utilCount++;
            }
            String capStatus = String.valueOf(loc.get("capacityStatus"));
            if ("NEAR_FULL".equals(capStatus) || "FULL".equals(capStatus)) {
                nearFullCount++;
            }
        }

        BigDecimal overallUtil = utilCount > 0
                ? utilSum.divide(BigDecimal.valueOf(utilCount), 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalLocations", totalLocations);
        summary.put("activeLocations", activeLocations);
        summary.put("totalMaterialsStored", storedMaterialIds.size());
        summary.put("totalValuation", totalValuation.setScale(2, RoundingMode.HALF_UP));
        summary.put("overallUtilizationPct", overallUtil);
        summary.put("nearFullCount", nearFullCount);

        List<Map<String, Object>> branches = branchRepository.findByCompany(company).stream()
                .map(b -> {
                    Map<String, Object> bDto = new LinkedHashMap<>();
                    bDto.put("id", b.getId());
                    bDto.put("name", b.getName());
                    return bDto;
                }).toList();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("summary", summary);
        res.put("locations", locations);
        res.put("branches", branches);
        return res;
    }

    public Map<String, Object> lookupByBarcode(Company company, String barcode) {
        if (barcode == null || barcode.isBlank()) {
            throw new IllegalArgumentException("Barcode is required.");
        }
        InvStorageLocation loc = locationRepository.findByCompanyAndBarcodeIgnoreCaseAndIsArchivedFalse(company, barcode.trim())
                .orElseThrow(() -> new IllegalArgumentException("No active storage location found for barcode: " + barcode.trim()));
        return listLocations(company, null, false).stream()
                .filter(dto -> Objects.equals(((Number) dto.get("id")).longValue(), loc.getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Storage location not found"));
    }

    @Transactional
    public InvStorageLocation saveLocation(Company company, Branch headerBranch, Long id, Map<String, Object> payload) {
        String name = trimOrNull(payload.get("name"));
        if (name == null) {
            throw new IllegalArgumentException("Storage location name is required.");
        }

        InvStorageLocation loc;
        if (id != null) {
            loc = requireCompanyLocation(company, id);
            if (Boolean.TRUE.equals(loc.getIsArchived())) {
                throw new IllegalArgumentException("Archived storage locations cannot be modified.");
            }
        } else {
            loc = new InvStorageLocation();
            loc.setCompany(company);
            loc.setIsActive(true);
            loc.setIsArchived(false);
        }

        Branch resolvedBranch = resolveLocationBranch(company, headerBranch, loc, id, payload);
        loc.setBranch(resolvedBranch);

        String locationCode = trimOrNull(payload.get("locationCode"));
        if (locationCode != null) {
            validateUniqueLocationCode(company, resolvedBranch, locationCode, id);
        }
        loc.setLocationCode(locationCode);

        String barcode = trimOrNull(payload.get("barcode"));
        if (barcode != null) {
            validateUniqueBarcode(company, barcode, id);
        }
        loc.setBarcode(barcode);

        InvStorageLocation parent = resolveParentLocation(company, id, payload);
        loc.setParentLocation(parent);

        loc.setName(name);
        String zone = trimOrNull(payload.get("zoneType"));
        loc.setZoneType(zone != null ? zone.toUpperCase(Locale.ROOT) : "WAREHOUSE");

        Object capObj = payload.get("capacityLimit");
        if (capObj != null && !String.valueOf(capObj).trim().isEmpty()) {
            BigDecimal cap = new BigDecimal(String.valueOf(capObj).trim());
            if (cap.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Capacity limit cannot be negative.");
            }
            loc.setCapacityLimit(cap);
        } else {
            loc.setCapacityLimit(null);
        }

        loc.setCapacityUnit(trimOrNull(payload.get("capacityUnit")));
        loc.setTemperatureRange(trimOrNull(payload.get("temperatureRange")));
        loc.setDescription(trimOrNull(payload.get("description")));

        if (payload.containsKey("isActive") && payload.get("isActive") != null) {
            loc.setIsActive(Boolean.parseBoolean(String.valueOf(payload.get("isActive"))));
        }

        return locationRepository.save(loc);
    }

    @Transactional
    public InvStorageLocation toggleLocationActive(Company company, Long id, boolean active) {
        InvStorageLocation loc = requireCompanyLocation(company, id);
        if (Boolean.TRUE.equals(loc.getIsArchived())) {
            throw new IllegalArgumentException("Archived storage locations cannot be reactivated.");
        }
        loc.setIsActive(active);
        return locationRepository.save(loc);
    }

    @Transactional
    public InvStorageLocation archiveLocation(Company company, Long id) {
        InvStorageLocation loc = requireCompanyLocation(company, id);
        List<InvLocationStock> stocks = locationStockRepository.findByCompanyAndLocation(company, loc);
        boolean hasStock = stocks.stream().anyMatch(s -> s.getQuantity() != null && s.getQuantity().compareTo(BigDecimal.ZERO) > 0);
        if (hasStock) {
            throw new IllegalArgumentException("Cannot archive or delete storage location while it still contains stock.");
        }
        List<InvStorageLocation> children = locationRepository.findByCompanyAndParentLocation(company, loc);
        boolean hasActiveChildren = children.stream().anyMatch(c -> !Boolean.TRUE.equals(c.getIsArchived()));
        if (hasActiveChildren) {
            throw new IllegalArgumentException("Cannot archive or delete storage location while it has active child locations.");
        }
        loc.setIsArchived(true);
        loc.setIsActive(false);
        return locationRepository.save(loc);
    }

    @Transactional
    public void assignMaterialToLocation(Company company, Branch headerBranch, Long locationId, Long materialId) {
        if (materialId == null) {
            throw new IllegalArgumentException("Material ID is required.");
        }
        InvStorageLocation loc = requireCompanyLocation(company, locationId);
        if (Boolean.TRUE.equals(loc.getIsArchived())) {
            throw new IllegalArgumentException("Cannot assign material to an archived storage location.");
        }
        InvMaterial mat = requireCompanyMaterial(company, materialId);

        if (locationStockRepository.findByLocationAndMaterial(loc, mat).isEmpty()) {
            InvLocationStock stock = new InvLocationStock();
            stock.setCompany(company);
            stock.setBranch(loc.getBranch() != null ? loc.getBranch() : headerBranch);
            stock.setLocation(loc);
            stock.setMaterial(mat);
            stock.setQuantity(BigDecimal.ZERO);
            locationStockRepository.save(stock);
        }
    }

    public List<Map<String, Object>> listLocationHistory(Company company, Long locationId) {
        InvStorageLocation loc = requireCompanyLocation(company, locationId);
        return movementRepository.findTop100ByCompanyAndLocationOrderByCreatedAtDescIdDesc(company, loc).stream()
                .map(this::toMovementDto)
                .toList();
    }

    public List<Map<String, Object>> listMaterialHistory(Company company, Long materialId) {
        InvMaterial mat = requireCompanyMaterial(company, materialId);
        return movementRepository.findTop100ByCompanyAndMaterialOrderByCreatedAtDescIdDesc(company, mat).stream()
                .map(this::toMovementDto)
                .toList();
    }

    public List<Map<String, Object>> listMovements(
            Company company,
            Long locationId,
            Long materialId,
            String movementType,
            Long branchIdFilter) {
        if (branchIdFilter != null) {
            requireCompanyBranch(company, branchIdFilter);
        }
        InvStorageLocation filterLoc = locationId != null ? requireCompanyLocation(company, locationId) : null;
        InvMaterial filterMat = materialId != null ? requireCompanyMaterial(company, materialId) : null;
        String filterType = trimOrNull(movementType);

        List<InvStockMovement> base;
        if (filterLoc != null) {
            base = movementRepository.findTop100ByCompanyAndLocationOrderByCreatedAtDescIdDesc(company, filterLoc);
        } else if (filterMat != null) {
            base = movementRepository.findTop100ByCompanyAndMaterialOrderByCreatedAtDescIdDesc(company, filterMat);
        } else {
            base = movementRepository.findTop200ByCompanyOrderByCreatedAtDescIdDesc(company);
        }

        return base.stream()
                .filter(m -> filterLoc == null || (m.getLocation() != null && m.getLocation().getId().equals(filterLoc.getId())))
                .filter(m -> filterMat == null || m.getMaterial().getId().equals(filterMat.getId()))
                .filter(m -> filterType == null || filterType.equalsIgnoreCase(m.getMovementType()))
                .filter(m -> branchIdFilter == null || (m.getBranch() != null && m.getBranch().getId().equals(branchIdFilter)))
                .map(this::toMovementDto)
                .toList();
    }

    @Transactional
    public Map<String, Object> transferStock(Company company, Branch headerBranch, Map<String, Object> payload, String actor) {
        String idempotencyKey = trimOrNull(payload.get("idempotencyKey"));
        if (idempotencyKey != null) {
            Optional<InvStockTransfer> existing = transferRepository.findByCompanyAndIdempotencyKey(company, idempotencyKey);
            if (existing.isPresent()) {
                Map<String, Object> dto = toTransferDto(existing.get());
                dto.put("idempotentReplay", true);
                return dto;
            }
        }

        if (payload.get("fromLocationId") == null || payload.get("toLocationId") == null) {
            throw new IllegalArgumentException("Source and destination storage locations are required.");
        }
        Long fromId = Long.parseLong(String.valueOf(payload.get("fromLocationId")));
        Long toId = Long.parseLong(String.valueOf(payload.get("toLocationId")));
        if (fromId.equals(toId)) {
            throw new IllegalArgumentException("Source and destination storage locations must be different.");
        }

        InvStorageLocation fromLoc = requireCompanyLocation(company, fromId);
        InvStorageLocation toLoc = requireCompanyLocation(company, toId);

        if (Boolean.TRUE.equals(fromLoc.getIsArchived()) || !Boolean.TRUE.equals(fromLoc.getIsActive())) {
            throw new IllegalArgumentException("Source storage location must be active.");
        }
        if (Boolean.TRUE.equals(toLoc.getIsArchived()) || !Boolean.TRUE.equals(toLoc.getIsActive())) {
            throw new IllegalArgumentException("Destination storage location must be active.");
        }

        if (headerBranch != null) {
            if (fromLoc.getBranch() != null && !fromLoc.getBranch().getId().equals(headerBranch.getId())) {
                throw new SecurityException("Access denied: source storage location belongs to a different branch.");
            }
            if (toLoc.getBranch() != null && !toLoc.getBranch().getId().equals(headerBranch.getId())) {
                throw new SecurityException("Access denied: destination storage location belongs to a different branch.");
            }
        }

        List<Map<String, Object>> itemPayloads = extractTransferItems(payload);
        if (itemPayloads.isEmpty()) {
            throw new IllegalArgumentException("At least one transfer item is required.");
        }

        LocalDate transferDate = LocalDate.now(ZoneOffset.UTC);
        if (payload.get("transferDate") != null && !String.valueOf(payload.get("transferDate")).isBlank()) {
            transferDate = LocalDate.parse(String.valueOf(payload.get("transferDate")).trim());
        }
        String reason = trimOrNull(payload.get("reason"));
        String notes = trimOrNull(payload.get("notes"));

        InvStockTransfer transfer = new InvStockTransfer();
        transfer.setCompany(company);
        transfer.setBranch(headerBranch != null ? headerBranch : fromLoc.getBranch());
        transfer.setTransferNumber("TRF-" + System.currentTimeMillis());
        transfer.setFromLocation(fromLoc);
        transfer.setToLocation(toLoc);
        transfer.setStatus("COMPLETED");
        transfer.setTransferDate(transferDate);
        transfer.setReason(reason);
        transfer.setIdempotencyKey(idempotencyKey);
        transfer.setNotes(notes);
        transfer.setCreatedBy(actor);
        transfer.setCompletedAt(LocalDateTime.now(ZoneOffset.UTC));
        transfer = transferRepository.save(transfer);

        String movementNotesOut = buildTransferNote("Transfer to " + toLoc.getName(), reason, notes);
        String movementNotesIn = buildTransferNote("Transfer from " + fromLoc.getName(), reason, notes);

        for (Map<String, Object> row : itemPayloads) {
            Long matId = Long.parseLong(String.valueOf(row.get("materialId")));
            BigDecimal qty = new BigDecimal(String.valueOf(row.get("quantity")));
            if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Transfer quantity must be greater than zero.");
            }
            InvMaterial mat = requireCompanyMaterial(company, matId);

            InvStockTransferItem item = new InvStockTransferItem();
            item.setTransfer(transfer);
            item.setMaterial(mat);
            item.setQuantity(qty);
            transfer.getItems().add(item);

            String baseKey = "TRF-" + transfer.getId() + "-" + mat.getId();
            Branch outBranch = fromLoc.getBranch() != null ? fromLoc.getBranch() : headerBranch;
            Branch inBranch = toLoc.getBranch() != null ? toLoc.getBranch() : headerBranch;

            List<InventoryLedgerService.ConsumedBatchSlice> slices = ledgerService.deductStockFefo(
                    company, outBranch, mat, fromLoc, qty, "TRANSFER_OUT",
                    "TRANSFER", transfer.getId(), baseKey + "-OUT",
                    movementNotesOut, actor);

            int idx = 0;
            for (InventoryLedgerService.ConsumedBatchSlice slice : slices) {
                idx++;
                ledgerService.addStock(
                        company, inBranch, mat, toLoc, slice.quantity(), slice.unitCost(),
                        slice.batchNumber(), slice.expiryDate(), "TRANSFER_IN",
                        "TRANSFER", transfer.getId(), baseKey + "-IN-" + idx,
                        movementNotesIn, actor);
            }
        }

        transfer = transferRepository.save(transfer);
        return toTransferDto(transfer);
    }

    public List<Map<String, Object>> listTransfers(Company company) {
        return listTransfers(company, null);
    }

    public List<Map<String, Object>> listTransfers(Company company, Long branchIdFilter) {
        if (branchIdFilter != null) {
            requireCompanyBranch(company, branchIdFilter);
        }
        return transferRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                .filter(t -> branchIdFilter == null || (t.getBranch() != null && t.getBranch().getId().equals(branchIdFilter)))
                .map(this::toTransferDto)
                .toList();
    }

    private Branch resolveLocationBranch(
            Company company,
            Branch headerBranch,
            InvStorageLocation existingLoc,
            Long id,
            Map<String, Object> payload) {
        if (payload.containsKey("branchId")) {
            Object bObj = payload.get("branchId");
            if (bObj == null || String.valueOf(bObj).isBlank()) {
                return null;
            }
            Long branchId = Long.parseLong(String.valueOf(bObj).trim());
            return requireCompanyBranch(company, branchId);
        }
        return id == null ? headerBranch : existingLoc.getBranch();
    }

    private Branch requireCompanyBranch(Company company, Long branchId) {
        Branch branch = branchRepository.findById(branchId)
                .orElseThrow(() -> new IllegalArgumentException("Branch not found: " + branchId));
        if (branch.getCompany() == null || !branch.getCompany().getId().equals(company.getId())) {
            throw new SecurityException("Access denied: branch does not belong to your company.");
        }
        return branch;
    }

    private InvStorageLocation requireCompanyLocation(Company company, Long locationId) {
        Optional<InvStorageLocation> scoped = locationRepository.findByIdAndCompany(locationId, company);
        if (scoped.isPresent()) {
            return scoped.get();
        }
        Optional<InvStorageLocation> anyLoc = locationRepository.findById(locationId);
        if (anyLoc.isPresent()) {
            if (anyLoc.get().getCompany() == null || !anyLoc.get().getCompany().getId().equals(company.getId())) {
                throw new SecurityException("Access denied: storage location belongs to another company.");
            }
            return anyLoc.get();
        }
        throw new IllegalArgumentException("Storage location not found");
    }

    private InvMaterial requireCompanyMaterial(Company company, Long materialId) {
        Optional<InvMaterial> scoped = materialRepository.findByIdAndCompany(materialId, company);
        if (scoped.isPresent()) {
            return scoped.get();
        }
        Optional<InvMaterial> anyMat = materialRepository.findById(materialId);
        if (anyMat.isPresent()) {
            if (anyMat.get().getCompany() == null || !anyMat.get().getCompany().getId().equals(company.getId())) {
                throw new SecurityException("Access denied: raw material belongs to another company.");
            }
            return anyMat.get();
        }
        throw new IllegalArgumentException("Raw material not found");
    }

    private void validateUniqueLocationCode(Company company, Branch branch, String locationCode, Long currentId) {
        Long branchId = branch != null ? branch.getId() : null;
        boolean exists = locationRepository.findByCompanyOrderByNameAsc(company).stream()
                .filter(l -> !Boolean.TRUE.equals(l.getIsArchived()))
                .filter(l -> currentId == null || !l.getId().equals(currentId))
                .filter(l -> Objects.equals(l.getBranchId(), branchId))
                .anyMatch(l -> l.getLocationCode() != null && l.getLocationCode().equalsIgnoreCase(locationCode));
        if (exists) {
            throw new IllegalArgumentException("Location code already exists in this branch: " + locationCode);
        }
    }

    private void validateUniqueBarcode(Company company, String barcode, Long currentId) {
        boolean exists = locationRepository.findByCompanyOrderByNameAsc(company).stream()
                .filter(l -> !Boolean.TRUE.equals(l.getIsArchived()))
                .filter(l -> currentId == null || !l.getId().equals(currentId))
                .anyMatch(l -> l.getBarcode() != null && l.getBarcode().equalsIgnoreCase(barcode));
        if (exists) {
            throw new IllegalArgumentException("Location barcode already exists: " + barcode);
        }
    }

    private InvStorageLocation resolveParentLocation(Company company, Long currentId, Map<String, Object> payload) {
        Object parentObj = payload.get("parentId");
        if (parentObj == null || String.valueOf(parentObj).isBlank()) {
            return null;
        }
        Long parentId = Long.parseLong(String.valueOf(parentObj).trim());
        if (currentId != null && currentId.equals(parentId)) {
            throw new IllegalArgumentException("A storage location cannot be its own parent.");
        }
        InvStorageLocation parent = requireCompanyLocation(company, parentId);
        if (Boolean.TRUE.equals(parent.getIsArchived())) {
            throw new IllegalArgumentException("Cannot assign an archived location as parent.");
        }
        InvStorageLocation cursor = parent;
        int guard = 0;
        while (cursor != null && guard++ < 50) {
            if (currentId != null && cursor.getId().equals(currentId)) {
                throw new IllegalArgumentException("Circular parent hierarchy is not allowed.");
            }
            cursor = cursor.getParentLocation();
        }
        return parent;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractTransferItems(Map<String, Object> payload) {
        if (payload.get("items") instanceof List<?> rawList && !rawList.isEmpty()) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (Object item : rawList) {
                if (item instanceof Map<?, ?> map) {
                    items.add((Map<String, Object>) map);
                }
            }
            return items;
        }
        if (payload.get("materialId") != null && payload.get("quantity") != null) {
            return List.of(Map.of(
                    "materialId", payload.get("materialId"),
                    "quantity", payload.get("quantity")
            ));
        }
        return List.of();
    }

    private Map<String, Object> toLocationDto(
            InvStorageLocation loc,
            Map<Long, InvStorageLocation> locById,
            long childCount,
            List<Map<String, Object>> stocks,
            List<InvLocationStock> rawStocks,
            BigDecimal totalQuantity,
            BigDecimal totalValuation) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", loc.getId());
        dto.put("name", loc.getName());
        dto.put("locationCode", loc.getLocationCode());
        dto.put("barcode", loc.getBarcode());
        dto.put("zoneType", loc.getZoneType());
        dto.put("parentId", loc.getParentId());
        dto.put("parentName", loc.getParentLocation() != null ? loc.getParentLocation().getName() : null);
        dto.put("branchId", loc.getBranchId());
        dto.put("branchName", loc.getBranch() != null ? loc.getBranch().getName() : "Global / All Branches");
        dto.put("capacityLimit", loc.getCapacityLimit());
        dto.put("capacityUnit", loc.getCapacityUnit());
        dto.put("temperatureRange", loc.getTemperatureRange());
        dto.put("description", loc.getDescription());
        dto.put("isActive", Boolean.TRUE.equals(loc.getIsActive()));
        dto.put("isArchived", Boolean.TRUE.equals(loc.getIsArchived()));
        dto.put("createdAt", loc.getCreatedAt());
        dto.put("childCount", childCount);
        dto.put("hierarchyPath", buildHierarchyPath(loc, locById));
        dto.put("materialCount", stocks.size());
        dto.put("nonZeroMaterialCount", rawStocks.stream()
                .filter(s -> s.getQuantity() != null && s.getQuantity().compareTo(BigDecimal.ZERO) > 0).count());
        dto.put("totalQuantity", totalQuantity);
        dto.put("totalValuation", totalValuation.setScale(2, RoundingMode.HALF_UP));
        dto.put("stocks", stocks);

        populateCapacityMetrics(dto, loc, rawStocks, totalQuantity);
        return dto;
    }

    private void populateCapacityMetrics(
            Map<String, Object> dto,
            InvStorageLocation loc,
            List<InvLocationStock> rawStocks,
            BigDecimal totalQuantity) {
        BigDecimal capLimit = loc.getCapacityLimit();
        String capUnit = trimOrNull(loc.getCapacityUnit());

        boolean unitMismatch = false;
        BigDecimal usedCapacity = totalQuantity;
        if (capUnit != null) {
            BigDecimal matchingQty = BigDecimal.ZERO;
            for (InvLocationStock s : rawStocks) {
                BigDecimal q = s.getQuantity() != null ? s.getQuantity() : BigDecimal.ZERO;
                if (q.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                String matUnit = trimOrNull(s.getMaterial().getConsumptionUnit());
                if (matUnit != null && matUnit.equalsIgnoreCase(capUnit)) {
                    matchingQty = matchingQty.add(q);
                } else {
                    unitMismatch = true;
                }
            }
            usedCapacity = matchingQty;
        }

        dto.put("usedCapacity", usedCapacity);
        dto.put("unitMismatch", unitMismatch);

        if (capLimit != null && capLimit.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal available = capLimit.subtract(usedCapacity).max(BigDecimal.ZERO);
            BigDecimal pct = usedCapacity.multiply(BigDecimal.valueOf(100))
                    .divide(capLimit, 1, RoundingMode.HALF_UP);
            String status = pct.compareTo(BigDecimal.valueOf(100)) >= 0
                    ? "FULL"
                    : (pct.compareTo(BigDecimal.valueOf(80)) >= 0 ? "NEAR_FULL" : "NORMAL");
            dto.put("availableCapacity", available);
            dto.put("utilizationPct", pct);
            dto.put("capacityStatus", status);
        } else {
            dto.put("availableCapacity", null);
            dto.put("utilizationPct", null);
            dto.put("capacityStatus", "NO_LIMIT");
        }
    }

    private String buildHierarchyPath(InvStorageLocation loc, Map<Long, InvStorageLocation> locById) {
        LinkedList<String> parts = new LinkedList<>();
        Set<Long> visited = new HashSet<>();
        InvStorageLocation cursor = loc;
        while (cursor != null && visited.add(cursor.getId())) {
            parts.addFirst(cursor.getName());
            Long parentId = cursor.getParentId();
            cursor = parentId != null ? locById.get(parentId) : null;
        }
        return String.join(" → ", parts);
    }

    private Map<String, Object> toMovementDto(InvStockMovement m) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", m.getId());
        dto.put("movementType", m.getMovementType());
        dto.put("materialId", m.getMaterial().getId());
        dto.put("materialName", m.getMaterial().getName());
        dto.put("unit", m.getMaterial().getConsumptionUnit());
        dto.put("locationId", m.getLocation() != null ? m.getLocation().getId() : null);
        dto.put("locationName", m.getLocation() != null ? m.getLocation().getName() : null);
        dto.put("branchId", m.getBranch() != null ? m.getBranch().getId() : null);
        dto.put("branchName", m.getBranch() != null ? m.getBranch().getName() : null);
        dto.put("quantityDelta", m.getQuantityDelta());
        dto.put("balanceAfter", m.getBalanceAfter());
        dto.put("referenceType", m.getReferenceType());
        dto.put("referenceId", m.getReferenceId());
        dto.put("notes", m.getNotes());
        dto.put("createdBy", m.getCreatedBy());
        dto.put("createdAt", m.getCreatedAt());
        return dto;
    }

    private Map<String, Object> toTransferDto(InvStockTransfer t) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", t.getId());
        dto.put("transferNumber", t.getTransferNumber());
        dto.put("fromLocationId", t.getFromLocation().getId());
        dto.put("fromLocationName", t.getFromLocation().getName());
        dto.put("toLocationId", t.getToLocation().getId());
        dto.put("toLocationName", t.getToLocation().getName());
        dto.put("branchId", t.getBranch() != null ? t.getBranch().getId() : null);
        dto.put("branchName", t.getBranch() != null ? t.getBranch().getName() : "Global");
        dto.put("status", t.getStatus());
        dto.put("transferDate", t.getTransferDate());
        dto.put("reason", t.getReason());
        dto.put("notes", t.getNotes());
        dto.put("idempotencyKey", t.getIdempotencyKey());
        dto.put("createdBy", t.getCreatedBy());
        dto.put("createdAt", t.getCreatedAt());
        dto.put("items", t.getItems().stream().map(i -> Map.of(
                "materialId", i.getMaterial().getId(),
                "materialName", i.getMaterial().getName(),
                "unit", i.getMaterial().getConsumptionUnit(),
                "quantity", i.getQuantity()
        )).toList());
        return dto;
    }

    private String buildTransferNote(String base, String reason, String notes) {
        List<String> parts = new ArrayList<>();
        parts.add(base);
        if (reason != null) {
            parts.add("Reason: " + reason);
        }
        if (notes != null) {
            parts.add(notes);
        }
        return String.join(" | ", parts);
    }

    private String trimOrNull(Object val) {
        if (val == null) {
            return null;
        }
        String s = String.valueOf(val).trim();
        return s.isEmpty() ? null : s;
    }
}
