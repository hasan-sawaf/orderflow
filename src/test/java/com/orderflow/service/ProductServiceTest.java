package com.orderflow.service;

import com.orderflow.config.CacheEvictionHelper;
import com.orderflow.dto.ProductRequest;
import com.orderflow.dto.ProductResponse;
import com.orderflow.dto.StockAdjustmentRequest;
import com.orderflow.entity.Category;
import com.orderflow.entity.Product;
import com.orderflow.exception.BusinessRuleException;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.exception.InsufficientStockException;
import com.orderflow.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryService categoryService;

    @Mock
    private CacheEvictionHelper cacheEvictionHelper;

    @InjectMocks
    private ProductService productService;

    @Test
    void createNormalizesSkuAndSavesProduct() {
        Category category = category(1L, "Electronics");
        ProductRequest request = new ProductRequest(
                "  laptop-pro-16 ",
                "ProBook 16",
                "Workstation",
                new BigDecimal("1499.9"),
                20,
                1L);

        when(productRepository.existsBySkuIgnoreCase("LAPTOP-PRO-16")).thenReturn(false);
        when(categoryService.getCategoryOrThrow(1L)).thenReturn(category);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            ReflectionTestUtils.setField(p, "id", 42L);
            return p;
        });

        ProductResponse response = productService.create(request);

        assertThat(response.id()).isEqualTo(42L);
        assertThat(response.sku()).isEqualTo("LAPTOP-PRO-16");
        assertThat(response.price()).isEqualByComparingTo("1499.90");
        assertThat(response.categoryName()).isEqualTo("Electronics");
        verify(cacheEvictionHelper).evictProduct(42L, "LAPTOP-PRO-16");
    }

    @Test
    void createRejectsDuplicateSku() {
        ProductRequest request = new ProductRequest(
                "SKU-1", "Mouse", null, new BigDecimal("25.00"), 10, 1L);
        when(productRepository.existsBySkuIgnoreCase("SKU-1")).thenReturn(true);

        assertThatThrownBy(() -> productService.create(request))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("SKU-1");
    }

    @Test
    void updateEvictsBothOldAndNewSkuCachesWhenSkuChanges() {
        Category category = category(1L, "Electronics");
        Product existing = product(10L, "OLD-SKU", "Old", new BigDecimal("100.00"), 5, category);
        ProductRequest request = new ProductRequest(
                "new-sku", "Updated", "Desc", new BigDecimal("120.00"), 8, 1L);

        when(productRepository.findWithCategoryById(10L)).thenReturn(Optional.of(existing));
        when(productRepository.existsBySkuIgnoreCaseAndIdNot("NEW-SKU", 10L)).thenReturn(false);
        when(categoryService.getCategoryOrThrow(1L)).thenReturn(category);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductResponse updated = productService.update(10L, request);

        assertThat(updated.sku()).isEqualTo("NEW-SKU");
        verify(cacheEvictionHelper).evictProduct(10L, "OLD-SKU");
        verify(cacheEvictionHelper).evictProduct(10L, "NEW-SKU");
    }

    @Test
    void adjustStockLocksRowAndUpdatesQuantity() {
        Category category = category(1L, "Electronics");
        Product existing = product(7L, "KB-01", "Keyboard", new BigDecimal("79.99"), 10, category);

        when(productRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(existing));
        when(productRepository.save(existing)).thenReturn(existing);

        ProductResponse response = productService.adjustStock(7L, new StockAdjustmentRequest(5, "Restock"));

        assertThat(response.stockQuantity()).isEqualTo(15);
        verify(cacheEvictionHelper).evictProduct(7L, "KB-01");
    }

    @Test
    void adjustStockThrowsWhenResultWouldBeNegative() {
        Category category = category(1L, "Electronics");
        Product existing = product(7L, "KB-01", "Keyboard", new BigDecimal("79.99"), 3, category);
        when(productRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> productService.adjustStock(7L, new StockAdjustmentRequest(-5, "Damaged")))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("KB-01");
    }

    @Test
    void searchRejectsInvalidPriceRange() {
        assertThatThrownBy(() -> productService.search(
                null, null, null, new BigDecimal("500.00"), new BigDecimal("100.00"), PageRequest.of(0, 20)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("minPrice");
    }

    @Test
    void findLowStockRejectsNegativeThreshold() {
        assertThatThrownBy(() -> productService.findLowStock(-1))
                .isInstanceOf(BusinessRuleException.class);
    }

    private static Category category(final Long id, final String name) {
        Category c = new Category(name, null);
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    private static Product product(
            final Long id, final String sku, final String name,
            final BigDecimal price, final int stock, final Category category) {
        Product p = new Product(sku, name, null, price, stock, category);
        ReflectionTestUtils.setField(p, "id", id);
        return p;
    }
}
