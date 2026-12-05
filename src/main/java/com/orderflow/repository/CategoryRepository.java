package com.orderflow.repository;

import com.orderflow.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    boolean existsByNameIgnoreCase(final String name);

    boolean existsByNameIgnoreCaseAndIdNot(final String name, final Long id);
}
