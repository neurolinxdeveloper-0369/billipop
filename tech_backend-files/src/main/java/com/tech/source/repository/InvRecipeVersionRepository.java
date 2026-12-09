package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvRecipe;
import com.tech.source.model.InvRecipeVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InvRecipeVersionRepository extends JpaRepository<InvRecipeVersion, Long> {
    List<InvRecipeVersion> findByCompanyAndRecipeOrderByVersionNumberDesc(Company company, InvRecipe recipe);
}
