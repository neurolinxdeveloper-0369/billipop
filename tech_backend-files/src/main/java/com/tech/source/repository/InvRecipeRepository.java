package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.Dish;
import com.tech.source.model.InvRecipe;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvRecipeRepository extends JpaRepository<InvRecipe, Long> {
    List<InvRecipe> findByCompanyOrderByUpdatedAtDesc(Company company);
    Optional<InvRecipe> findByIdAndCompany(Long id, Company company);
    Optional<InvRecipe> findByCompanyAndDish(Company company, Dish dish);
}
