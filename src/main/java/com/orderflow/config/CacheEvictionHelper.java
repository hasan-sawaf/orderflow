package com.orderflow.config;

import com.orderflow.entity.Product;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Locale;

@Component
public class CacheEvictionHelper {

    private final CacheManager cacheManager;

    public CacheEvictionHelper(final CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public void evictProduct(final Long productId, final String sku) {
        evict(CacheNames.PRODUCT_BY_ID, productId);
        if (sku != null && !sku.isBlank()) {
            evict(CacheNames.PRODUCT_BY_SKU, normalizeKey(sku));
        }
    }

    public void evictProducts(final Collection<Product> products) {
        for (Product product : products) {
            evictProduct(product.getId(), product.getSku());
        }
    }

    public void evictOrder(final Long orderId) {
        evict(CacheNames.ORDER_BY_ID, orderId);
    }

    public void evictCustomer(final Long customerId) {
        evict(CacheNames.CUSTOMER_BY_ID, customerId);
    }

    public void evictCategory(final Long categoryId) {
        evict(CacheNames.CATEGORY_BY_ID, categoryId);
        evict(CacheNames.CATEGORIES_ALL, "all");
    }

    public static String normalizeKey(final String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private void evict(final String cacheName, final Object key) {
        if (key == null) {
            return;
        }
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.evict(key);
        }
    }
}
