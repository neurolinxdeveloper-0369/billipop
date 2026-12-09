package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Shared transactional stock engine handling location stock, FEFO/FIFO batches,
 * weighted-average cost updates, concurrency lock striping, and idempotent stock movement ledger entries.
 */
@Service
public class InventoryLedgerService {

    private final InvMaterialRepository materialRepository;
    private final InvLocationStockRepository locationStockRepository;
    private final InvStockBatchRepository batchRepository;
    private final InvStockMovementRepository movementRepository;
    private final ConcurrentHashMap<String, ReentrantLock> materialLocks = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private StockThresholdMonitorService thresholdMonitor;

    public InventoryLedgerService(
            InvMaterialRepository materialRepository,
            InvLocationStockRepository locationStockRepository,
            InvStockBatchRepository batchRepository,
            InvStockMovementRepository movementRepository) {
        this.materialRepository = materialRepository;
        this.locationStockRepository = locationStockRepository;
        this.batchRepository = batchRepository;
        this.movementRepository = movementRepository;
    }

    public record ConsumedBatchSlice(BigDecimal quantity, BigDecimal unitCost, LocalDate expiryDate, String batchNumber) {}

    private ReentrantLock acquireMaterialLock(Company company, InvMaterial material) {
        String key = (company != null ? company.getId() : 0L) + ":" + (material != null ? material.getId() : 0L);
        ReentrantLock lock = materialLocks.computeIfAbsent(key, k -> new ReentrantLock());
        lock.lock();
        return lock;
    }

    @Transactional
    public InvStockBatch addStock(
            Company company,
            Branch branch,
            InvMaterial material,
            InvStorageLocation location,
            BigDecimal qtyInConsumptionUnit,
            BigDecimal unitCostPerConsumptionUnit,
            String batchNumber,
            LocalDate expiryDate,
            String movementType,
            String referenceType,
            Long referenceId,
            String idempotencyKey,
            String notes,
            String actor) {
        return addStock(company, branch, material, location, qtyInConsumptionUnit, unitCostPerConsumptionUnit,
                batchNumber, expiryDate, movementType, referenceType, referenceId, idempotencyKey, notes, null, actor);
    }

    @Transactional
    public InvStockBatch addStock(
            Company company,
            Branch branch,
            InvMaterial material,
            InvStorageLocation location,
            BigDecimal qtyInConsumptionUnit,
            BigDecimal unitCostPerConsumptionUnit,
            String batchNumber,
            LocalDate expiryDate,
            String movementType,
            String referenceType,
            Long referenceId,
            String idempotencyKey,
            String notes,
            String reason,
            String actor) {

        if (qtyInConsumptionUnit == null || qtyInConsumptionUnit.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Quantity to add must be greater than zero.");
        }

        ReentrantLock lock = acquireMaterialLock(company, material);
        try {
            if (idempotencyKey != null && movementRepository.findByCompanyAndIdempotencyKey(company, idempotencyKey).isPresent()) {
                throw new IllegalStateException("Duplicate stock movement rejected for key: " + idempotencyKey);
            }

            BigDecimal safeCost = unitCostPerConsumptionUnit != null ? unitCostPerConsumptionUnit : material.getAverageCost();
            if (safeCost == null || safeCost.compareTo(BigDecimal.ZERO) < 0) {
                safeCost = BigDecimal.ZERO;
            }

            BigDecimal existingQty = material.getCurrentStock() != null ? material.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal existingAvg = material.getAverageCost() != null ? material.getAverageCost() : BigDecimal.ZERO;
            BigDecimal newTotalQty = existingQty.add(qtyInConsumptionUnit);

            if (("GOODS_RECEIPT".equals(movementType) || "OPENING_STOCK".equals(movementType))
                    && newTotalQty.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal baseExistingQty = existingQty.max(BigDecimal.ZERO);
                BigDecimal totalValue = baseExistingQty.multiply(existingAvg).add(qtyInConsumptionUnit.multiply(safeCost));
                BigDecimal denom = baseExistingQty.add(qtyInConsumptionUnit);
                if (denom.compareTo(BigDecimal.ZERO) > 0) {
                    material.setAverageCost(totalValue.divide(denom, 4, RoundingMode.HALF_UP));
                }
            }

            material.setCurrentStock(newTotalQty);
            material.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            materialRepository.save(material);

            InvLocationStock locStock = locationStockRepository.findByLocationAndMaterial(location, material)
                    .orElseGet(() -> {
                        InvLocationStock s = new InvLocationStock();
                        s.setCompany(company);
                        s.setBranch(branch);
                        s.setLocation(location);
                        s.setMaterial(material);
                        s.setQuantity(BigDecimal.ZERO);
                        return s;
                    });
            locStock.setQuantity(locStock.getQuantity().add(qtyInConsumptionUnit));
            locStock.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            locationStockRepository.save(locStock);

            InvStockBatch batch = new InvStockBatch();
            batch.setCompany(company);
            batch.setBranch(branch);
            batch.setMaterial(material);
            batch.setLocation(location);
            batch.setBatchNumber(batchNumber != null && !batchNumber.isBlank() ? batchNumber : "BATCH-" + System.currentTimeMillis());
            batch.setInitialQty(qtyInConsumptionUnit);
            batch.setRemainingQty(qtyInConsumptionUnit);
            batch.setUnitCost(safeCost);
            batch.setExpiryDate(expiryDate);
            batch.setReceivedAt(LocalDateTime.now(ZoneOffset.UTC));
            batch = batchRepository.save(batch);

            recordMovement(company, branch, material, location, batch, movementType,
                    qtyInConsumptionUnit, existingQty, newTotalQty, safeCost,
                    referenceType, referenceId, idempotencyKey, notes, reason, actor);

            if (thresholdMonitor != null) {
                thresholdMonitor.evaluateAndMonitorStockChange(company, branch, material, movementType, actor);
            }

            return batch;
        } finally {
            lock.unlock();
        }
    }

    @Transactional
    public List<ConsumedBatchSlice> deductStockFefo(
            Company company,
            Branch branch,
            InvMaterial material,
            InvStorageLocation location,
            BigDecimal qtyInConsumptionUnit,
            String movementType,
            String referenceType,
            Long referenceId,
            String idempotencyKey,
            String notes,
            String actor) {
        return deductStock(company, branch, material, location, qtyInConsumptionUnit, movementType,
                referenceType, referenceId, idempotencyKey, notes, null, actor, false);
    }

    @Transactional
    public List<ConsumedBatchSlice> deductStock(
            Company company,
            Branch branch,
            InvMaterial material,
            InvStorageLocation location,
            BigDecimal qtyInConsumptionUnit,
            String movementType,
            String referenceType,
            Long referenceId,
            String idempotencyKey,
            String notes,
            String reason,
            String actor,
            boolean allowNegative) {

        if (qtyInConsumptionUnit == null || qtyInConsumptionUnit.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Quantity to deduct must be greater than zero.");
        }

        ReentrantLock lock = acquireMaterialLock(company, material);
        try {
            if (idempotencyKey != null && movementRepository.findByCompanyAndIdempotencyKey(company, idempotencyKey).isPresent()) {
                throw new IllegalStateException("Duplicate stock movement rejected for key: " + idempotencyKey);
            }

            InvLocationStock locStock = locationStockRepository.findByLocationAndMaterial(location, material)
                    .orElseGet(() -> {
                        if (!allowNegative) {
                            throw new IllegalStateException(
                                    "Insufficient stock for " + material.getName() + " in location " + location.getName());
                        }
                        InvLocationStock s = new InvLocationStock();
                        s.setCompany(company);
                        s.setBranch(branch);
                        s.setLocation(location);
                        s.setMaterial(material);
                        s.setQuantity(BigDecimal.ZERO);
                        return s;
                    });

            if (!allowNegative && locStock.getQuantity().compareTo(qtyInConsumptionUnit) < 0) {
                throw new IllegalStateException(
                        "Insufficient stock for " + material.getName() + " in " + location.getName()
                                + " (available: " + locStock.getQuantity() + ", required: " + qtyInConsumptionUnit + ")");
            }

            boolean useFifo = "FIFO".equalsIgnoreCase(material.getAllocationStrategy());
            List<InvStockBatch> batches = useFifo
                    ? batchRepository.findAvailableBatchesFifo(company, material, location, BigDecimal.ZERO)
                    : batchRepository.findAvailableBatchesFefo(company, material, location, BigDecimal.ZERO);

            BigDecimal remainingToDeduct = qtyInConsumptionUnit;
            List<ConsumedBatchSlice> consumed = new ArrayList<>();
            InvStockBatch primaryBatch = null;

            for (InvStockBatch batch : batches) {
                if (remainingToDeduct.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                if (primaryBatch == null) {
                    primaryBatch = batch;
                }
                BigDecimal take = batch.getRemainingQty().min(remainingToDeduct);
                batch.setRemainingQty(batch.getRemainingQty().subtract(take));
                batchRepository.save(batch);
                consumed.add(new ConsumedBatchSlice(take, batch.getUnitCost(), batch.getExpiryDate(), batch.getBatchNumber()));
                remainingToDeduct = remainingToDeduct.subtract(take);
            }

            if (remainingToDeduct.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal fallbackCost = material.getAverageCost() != null ? material.getAverageCost() : BigDecimal.ZERO;
                consumed.add(new ConsumedBatchSlice(remainingToDeduct, fallbackCost, null, "UNBATCHED"));
            }

            locStock.setQuantity(locStock.getQuantity().subtract(qtyInConsumptionUnit));
            locStock.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            locationStockRepository.save(locStock);

            BigDecimal existingQty = material.getCurrentStock() != null ? material.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal newMaterialStock = existingQty.subtract(qtyInConsumptionUnit);
            if (!allowNegative && newMaterialStock.compareTo(BigDecimal.ZERO) < 0) {
                newMaterialStock = BigDecimal.ZERO;
            }
            material.setCurrentStock(newMaterialStock);
            material.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            materialRepository.save(material);

            BigDecimal totalCost = consumed.stream()
                    .map(s -> s.quantity().multiply(s.unitCost()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal effectiveUnitCost = totalCost.divide(qtyInConsumptionUnit, 4, RoundingMode.HALF_UP);

            recordMovement(company, branch, material, location, primaryBatch, movementType,
                    qtyInConsumptionUnit.negate(), existingQty, newMaterialStock, effectiveUnitCost,
                    referenceType, referenceId, idempotencyKey, notes, reason, actor);

            if (thresholdMonitor != null) {
                thresholdMonitor.evaluateAndMonitorStockChange(company, branch, material, movementType, actor);
            }

            return consumed;
        } finally {
            lock.unlock();
        }
    }

    @Transactional
    public void adjustLocationStock(
            Company company,
            Branch branch,
            InvMaterial material,
            InvStorageLocation location,
            BigDecimal countedQty,
            String referenceType,
            Long referenceId,
            String notes,
            String actor) {

        InvLocationStock locStock = locationStockRepository.findByLocationAndMaterial(location, material)
                .orElseGet(() -> {
                    InvLocationStock s = new InvLocationStock();
                    s.setCompany(company);
                    s.setBranch(branch);
                    s.setLocation(location);
                    s.setMaterial(material);
                    s.setQuantity(BigDecimal.ZERO);
                    return s;
                });

        BigDecimal delta = countedQty.subtract(locStock.getQuantity());
        if (delta.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }

        if (delta.compareTo(BigDecimal.ZERO) > 0) {
            addStock(company, branch, material, location, delta, material.getAverageCost(),
                    "ADJ-" + referenceId, null, "ADJUSTMENT", referenceType, referenceId,
                    "ADJ-" + referenceType + "-" + referenceId + "-" + material.getId(), notes, "Cycle count adjustment", actor);
        } else {
            deductStock(company, branch, material, location, delta.abs(), "ADJUSTMENT",
                    referenceType, referenceId, "ADJ-" + referenceType + "-" + referenceId + "-" + material.getId(),
                    notes, "Cycle count adjustment", actor, false);
        }
    }

    private void recordMovement(
            Company company,
            Branch branch,
            InvMaterial material,
            InvStorageLocation location,
            InvStockBatch batch,
            String movementType,
            BigDecimal quantityDelta,
            BigDecimal balanceBefore,
            BigDecimal balanceAfter,
            BigDecimal unitCost,
            String referenceType,
            Long referenceId,
            String idempotencyKey,
            String notes,
            String reason,
            String actor) {
        InvStockMovement movement = new InvStockMovement();
        movement.setCompany(company);
        movement.setBranch(branch);
        movement.setMaterial(material);
        movement.setLocation(location);
        movement.setBatch(batch);
        movement.setMovementType(movementType);
        movement.setQuantityDelta(quantityDelta);
        movement.setBalanceBefore(balanceBefore != null ? balanceBefore : BigDecimal.ZERO);
        movement.setBalanceAfter(balanceAfter);
        movement.setUnit(material != null ? material.getConsumptionUnit() : null);
        movement.setUnitCost(unitCost != null ? unitCost : BigDecimal.ZERO);
        movement.setReferenceType(referenceType);
        movement.setReferenceId(referenceId);
        movement.setIdempotencyKey(idempotencyKey);
        movement.setNotes(notes);
        movement.setReason(reason);
        movement.setCreatedBy(actor);
        movement.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        movementRepository.save(movement);
    }
}
