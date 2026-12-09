package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvMaterial;
import com.tech.source.model.InvStockBatch;
import com.tech.source.model.InvStorageLocation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;

public interface InvStockBatchRepository extends JpaRepository<InvStockBatch, Long> {
    List<InvStockBatch> findByCompanyOrderByReceivedAtDesc(Company company);
    List<InvStockBatch> findByCompanyAndMaterialOrderByReceivedAtDesc(Company company, InvMaterial material);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM InvStockBatch b WHERE b.company = :company AND b.material = :material " +
           "AND b.location = :location AND b.remainingQty > :zero " +
           "ORDER BY CASE WHEN b.expiryDate IS NULL THEN 1 ELSE 0 END, b.expiryDate ASC, b.receivedAt ASC, b.id ASC")
    List<InvStockBatch> findAvailableBatchesFefo(
            @Param("company") Company company,
            @Param("material") InvMaterial material,
            @Param("location") InvStorageLocation location,
            @Param("zero") BigDecimal zero);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM InvStockBatch b WHERE b.company = :company AND b.material = :material " +
           "AND b.location = :location AND b.remainingQty > :zero " +
           "ORDER BY b.receivedAt ASC, b.id ASC")
    List<InvStockBatch> findAvailableBatchesFifo(
            @Param("company") Company company,
            @Param("material") InvMaterial material,
            @Param("location") InvStorageLocation location,
            @Param("zero") BigDecimal zero);
}
