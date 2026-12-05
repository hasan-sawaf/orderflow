package com.orderflow.config;

import com.orderflow.dto.CategoryResponse;
import com.orderflow.dto.CustomerResponse;
import com.orderflow.dto.OrderResponse;
import com.orderflow.dto.ProductResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Configuration
@EnableCaching
public class RedisCacheConfig implements CachingConfigurer {

    private static final String KEY_PREFIX = "orderflow::";

    private final CacheProperties cacheProperties;

    public RedisCacheConfig(final CacheProperties cacheProperties) {
        this.cacheProperties = cacheProperties;
    }

    @Bean
    @Primary
    @ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis", matchIfMissing = true)
    public CacheManager redisCacheManager(
            final RedisConnectionFactory connectionFactory,
            final ObjectMapper objectMapper) {

        RedisCacheConfiguration defaultConfig = baseConfig(cacheProperties.productsTtl(), RedisSerializer.json());

        JavaType categoryListType = objectMapper.getTypeFactory()
                .constructCollectionType(List.class, CategoryResponse.class);

        Map<String, RedisCacheConfiguration> perCacheConfigs = new HashMap<>();
        perCacheConfigs.put(
                CacheNames.CATEGORIES_ALL,
                baseConfig(cacheProperties.categoriesTtl(), new JacksonJsonRedisSerializer<>(objectMapper, categoryListType)));
        perCacheConfigs.put(
                CacheNames.CATEGORY_BY_ID,
                baseConfig(cacheProperties.categoriesTtl(), new JacksonJsonRedisSerializer<>(objectMapper, CategoryResponse.class)));
        perCacheConfigs.put(
                CacheNames.PRODUCT_BY_ID,
                baseConfig(cacheProperties.productsTtl(), new JacksonJsonRedisSerializer<>(objectMapper, ProductResponse.class)));
        perCacheConfigs.put(
                CacheNames.PRODUCT_BY_SKU,
                baseConfig(cacheProperties.productsTtl(), new JacksonJsonRedisSerializer<>(objectMapper, ProductResponse.class)));
        perCacheConfigs.put(
                CacheNames.CUSTOMER_BY_ID,
                baseConfig(cacheProperties.customersTtl(), new JacksonJsonRedisSerializer<>(objectMapper, CustomerResponse.class)));
        perCacheConfigs.put(
                CacheNames.ORDER_BY_ID,
                baseConfig(cacheProperties.ordersTtl(), new JacksonJsonRedisSerializer<>(objectMapper, OrderResponse.class)));

        RedisCacheManager rawRedisCacheManager = RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaultConfig)
                .withInitialCacheConfigurations(perCacheConfigs)
                .build();
        rawRedisCacheManager.initializeCaches();

        return new CircuitBreakingCacheManager(rawRedisCacheManager, cacheProperties.failureCooldown());
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new ResilientCacheErrorHandler(cacheProperties.failureCooldown());
    }

    private RedisCacheConfiguration baseConfig(final Duration ttl, final RedisSerializer<?> valueSerializer) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .prefixCacheNameWith(KEY_PREFIX)
                .disableCachingNullValues()
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.string()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(valueSerializer));
    }
}
