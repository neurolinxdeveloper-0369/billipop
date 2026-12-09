package com.tech.source.repository;

import com.tech.source.model.MenuItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface MenuItemRepository extends JpaRepository<MenuItem, Long> {
    Optional<MenuItem> findByName(String name);
    Optional<MenuItem> findFirstByNameAndIndustryType(String name, String industryType);
}
