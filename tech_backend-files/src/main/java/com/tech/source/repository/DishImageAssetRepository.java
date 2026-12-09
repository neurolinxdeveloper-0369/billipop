package com.tech.source.repository;

import com.tech.source.model.DishImageAsset;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface DishImageAssetRepository extends JpaRepository<DishImageAsset, Long> {
    Optional<DishImageAsset> findByDishIdAndCompanyId(Long dishId, Long companyId);
    Optional<DishImageAsset> findByDishId(Long dishId);
}
