package com.orderflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "orderflow.cache")
public record CacheProperties(
        Duration categoriesTtl,
        Duration productsTtl,
        Duration customersTtl,
        Duration ordersTtl,
        Duration failureCooldown) {

    public CacheProperties {
        if (categoriesTtl == null) {
            categoriesTtl = Duration.ofMinutes(10);
        }
        if (productsTtl == null) {
            productsTtl = Duration.ofMinutes(5);
        }
        if (customersTtl == null) {
            customersTtl = Duration.ofMinutes(5);
        }
        if (ordersTtl == null) {
            ordersTtl = Duration.ofMinutes(2);
        }
        if (failureCooldown == null) {
            failureCooldown = Duration.ofSeconds(30);
        }
    }
}
