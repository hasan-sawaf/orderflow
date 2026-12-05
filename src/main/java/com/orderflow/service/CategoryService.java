package com.orderflow.service;

import com.orderflow.config.CacheNames;
import com.orderflow.dto.CategoryRequest;
import com.orderflow.dto.CategoryResponse;
import com.orderflow.entity.Category;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.exception.ResourceNotFoundException;
import com.orderflow.repository.CategoryRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;

    public CategoryService(final CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Cacheable(cacheNames = CacheNames.CATEGORIES_ALL, key = "'all'")
    public List<CategoryResponse> findAll() {
        return categoryRepository.findAll(Sort.by("name").ascending())
                .stream()
                .map(CategoryResponse::from)
                .toList();
    }

    @Cacheable(cacheNames = CacheNames.CATEGORY_BY_ID, key = "#id")
    public CategoryResponse findById(final Long id) {
        return CategoryResponse.from(getCategoryOrThrow(id));
    }

    @Transactional
    @CacheEvict(cacheNames = CacheNames.CATEGORIES_ALL, key = "'all'")
    public CategoryResponse create(final CategoryRequest request) {
        String trimmedName = request.name().trim();
        if (categoryRepository.existsByNameIgnoreCase(trimmedName)) {
            throw new DuplicateResourceException("Category already exists: " + trimmedName);
        }

        Category category = new Category(trimmedName, normalizeOptional(request.description()));
        Category saved = categoryRepository.save(category);
        return CategoryResponse.from(saved);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.CATEGORY_BY_ID, key = "#id"),
            @CacheEvict(cacheNames = CacheNames.CATEGORIES_ALL, key = "'all'")
    })
    public CategoryResponse update(final Long id, final CategoryRequest request) {
        Category category = getCategoryOrThrow(id);
        String trimmedName = request.name().trim();

        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(trimmedName, id)) {
            throw new DuplicateResourceException("Category already exists: " + trimmedName);
        }

        category.setName(trimmedName);
        category.setDescription(normalizeOptional(request.description()));
        return CategoryResponse.from(categoryRepository.save(category));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.CATEGORY_BY_ID, key = "#id"),
            @CacheEvict(cacheNames = CacheNames.CATEGORIES_ALL, key = "'all'")
    })
    public void delete(final Long id) {
        Category category = getCategoryOrThrow(id);
        categoryRepository.delete(category);
    }

    public Category getCategoryOrThrow(final Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + id));
    }

    private static String normalizeOptional(final String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
