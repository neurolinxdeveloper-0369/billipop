package com.tech.source.repository;

import com.tech.source.model.DishImageHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface DishImageHistoryRepository extends JpaRepository<DishImageHistory, Long> {
    List<DishImageHistory> findByDishIdAndCompanyIdOrderByCreatedAtDescIdDesc(Long dishId, Long companyId);
    Optional<DishImageHistory> findByIdAndDishIdAndCompanyId(Long id, Long dishId, Long companyId);
}
