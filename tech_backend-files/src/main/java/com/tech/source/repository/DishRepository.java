package com.tech.source.repository;
import com.tech.source.model.Dish;
import com.tech.source.model.Company;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface DishRepository extends JpaRepository<Dish, Long> {
    List<Dish> findByCompany(Company company);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Dish d WHERE d.id = :id AND d.company = :company")
    Optional<Dish> findByIdAndCompanyForUpdate(@Param("id") Long id, @Param("company") Company company);
}