package com.orderflow.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "orderflow.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        String storage,
        boolean trustProxyHeaders,
        int readRequestsPerMinute,
        int writeRequestsPerMinute,
        int orderCreateRequestsPerMinute,
        Duration redisFailureCooldown,
        List<String> excludedPaths) {

    public RateLimitProperties {
        if (storage == null || storage.isBlank()) {
            storage = "redis";
        }
        if (readRequestsPerMinute <= 0) {
            readRequestsPerMinute = 100;
        }
        if (writeRequestsPerMinute <= 0) {
            writeRequestsPerMinute = 30;
        }
        if (orderCreateRequestsPerMinute <= 0) {
            orderCreateRequestsPerMinute = 15;
        }
        if (redisFailureCooldown == null) {
            redisFailureCooldown = Duration.ofSeconds(30);
        }
        if (excludedPaths == null) {
            excludedPaths = List.of("/swagger-ui", "/v3/api-docs", "/actuator", "/error");
        }
    }

    public int limitFor(final RateLimitPolicy policy) {
        return switch (policy) {
            case READ -> readRequestsPerMinute;
            case WRITE -> writeRequestsPerMinute;
            case ORDER_CREATE -> orderCreateRequestsPerMinute;
        };
    }

    public boolean useRedis() {
        return "redis".equalsIgnoreCase(storage);
    }
}
