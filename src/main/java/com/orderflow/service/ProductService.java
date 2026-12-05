package com.orderflow.service;

import com.orderflow.config.CacheEvictionHelper;
import com.orderflow.config.CacheNames;
import com.orderflow.dto.PagedResponse;
import com.orderflow.dto.ProductRequest;
import com.orderflow.dto.ProductResponse;
import com.orderflow.dto.StockAdjustmentRequest;
import com.orderflow.entity.Category;
import com.orderflow.entity.Product;
import com.orderflow.exception.BusinessRuleException;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.exception.ResourceNotFoundException;
import com.orderflow.repository.ProductRepository;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository productRepository;
    private final CategoryService categoryService;
    private final CacheEvictionHelper cacheEvictionHelper;

    public ProductService(
            final ProductRepository productRepository,
            final CategoryService categoryService,
            final CacheEvictionHelper cacheEvictionHelper) {
        this.productRepository = productRepository;
        this.categoryService = categoryService;
        this.cacheEvictionHelper = cacheEvictionHelper;
    }

    public PagedResponse<ProductResponse> search(
            final Long categoryId,
            final String search,
            final Boolean inStockOnly,
            final BigDecimal minPrice,
            final BigDecimal maxPrice,
            final Pageable pageable) {

        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BusinessRuleException("minPrice must be less than or equal to maxPrice");
        }

        Specification<Product> spec = buildSearchSpec(categoryId, search, inStockOnly, minPrice, maxPrice);
        Page<ProductResponse> page = productRepository.findAll(spec, pageable).map(ProductResponse::from);
        return PagedResponse.from(page);
    }

    @Cacheable(cacheNames = CacheNames.PRODUCT_BY_ID, key = "#id")
    public ProductResponse findById(final Long id) {
        return ProductResponse.from(getProductWithCategoryOrThrow(id));
    }

    @Cacheable(
            cacheNames = CacheNames.PRODUCT_BY_SKU,
            key = "T(com.orderflow.config.CacheEvictionHelper).normalizeKey(#sku)")
    public ProductResponse findBySku(final String sku) {
        String normalized = normalizeSku(sku);
        Product product = productRepository.findBySkuIgnoreCase(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with SKU: " + normalized));
        return ProductResponse.from(product);
    }

    public List<ProductResponse> findLowStock(final int threshold) {
        if (threshold < 0) {
            throw new BusinessRuleException("Low-stock threshold must be zero or positive");
        }
        return productRepository.findByStockQuantityLessThanEqualOrderByStockQuantityAscNameAsc(threshold)
                .stream()
                .map(ProductResponse::from)
                .toList();
    }

    @Transactional
    public ProductResponse create(final ProductRequest request) {
        String sku = normalizeSku(request.sku());
        if (productRepository.existsBySkuIgnoreCase(sku)) {
            throw new DuplicateResourceException("Product already exists with SKU: " + sku);
        }

        Category category = categoryService.getCategoryOrThrow(request.categoryId());
        Product product = new Product(
                sku,
                request.name().trim(),
                normalizeOptional(request.description()),
                request.price().setScale(2, RoundingMode.HALF_UP),
                request.stockQuantity(),
                category);

        Product saved = productRepository.save(product);
        cacheEvictionHelper.evictProduct(saved.getId(), saved.getSku());
        return ProductResponse.from(saved);
    }

    @Transactional
    public ProductResponse update(final Long id, final ProductRequest request) {
        Product product = getProductWithCategoryOrThrow(id);
        String previousSku = product.getSku();
        String newSku = normalizeSku(request.sku());

        if (productRepository.existsBySkuIgnoreCaseAndIdNot(newSku, id)) {
            throw new DuplicateResourceException("Product already exists with SKU: " + newSku);
        }

        Category category = categoryService.getCategoryOrThrow(request.categoryId());
        product.setSku(newSku);
        product.setName(request.name().trim());
        product.setDescription(normalizeOptional(request.description()));
        product.setPrice(request.price().setScale(2, RoundingMode.HALF_UP));
        product.setStockQuantity(request.stockQuantity());
        product.setCategory(category);

        Product saved = productRepository.save(product);
        cacheEvictionHelper.evictProduct(id, previousSku);
        if (!previousSku.equalsIgnoreCase(newSku)) {
            cacheEvictionHelper.evictProduct(id, newSku);
        }
        return ProductResponse.from(saved);
    }

    @Transactional
    public ProductResponse adjustStock(final Long id, final StockAdjustmentRequest request) {
        Product product = productRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));

        int previousStock = product.getStockQuantity();
        product.adjustStock(request.quantityDelta());
        Product saved = productRepository.save(product);

        log.info("Stock adjusted for product [id={}, sku={}]: {} -> {} (delta={}, reason={})",
                saved.getId(),
                saved.getSku(),
                previousStock,
                saved.getStockQuantity(),
                request.quantityDelta(),
                request.reason() != null ? request.reason().trim() : "N/A");

        cacheEvictionHelper.evictProduct(saved.getId(), saved.getSku());
        return ProductResponse.from(saved);
    }

    @Transactional
    public void delete(final Long id) {
        Product product = getProductWithCategoryOrThrow(id);
        String sku = product.getSku();
        productRepository.delete(product);
        cacheEvictionHelper.evictProduct(id, sku);
    }

    public Product getProductWithCategoryOrThrow(final Long id) {
        return productRepository.findWithCategoryById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));
    }

    private static Specification<Product> buildSearchSpec(
            final Long categoryId,
            final String search,
            final Boolean inStockOnly,
            final BigDecimal minPrice,
            final BigDecimal maxPrice) {

        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                Predicate nameMatch = cb.like(cb.lower(root.get("name")), pattern);
                Predicate skuMatch = cb.like(cb.lower(root.get("sku")), pattern);
                predicates.add(cb.or(nameMatch, skuMatch));
            }
            if (Boolean.TRUE.equals(inStockOnly)) {
                predicates.add(cb.greaterThan(root.get("stockQuantity"), 0));
            }
            if (minPrice != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("price"), minPrice));
            }
            if (maxPrice != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("price"), maxPrice));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String normalizeSku(final String sku) {
        return sku.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeOptional(final String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
