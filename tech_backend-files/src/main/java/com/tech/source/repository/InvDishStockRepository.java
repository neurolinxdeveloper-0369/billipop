package com.tech.source.repository;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.model.Dish;
import com.tech.source.model.InvDishStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.List;
import java.util.Optional;

public interface InvDishStockRepository extends JpaRepository<InvDishStock, Long> {
    List<InvDishStock> findByCompany(Company company);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvDishStock> findByCompanyAndBranchAndDish(Company company, Branch branch, Dish dish);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvDishStock> findByCompanyAndBranchIsNullAndDish(Company company, Dish dish);
}
