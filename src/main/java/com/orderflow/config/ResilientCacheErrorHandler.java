package com.orderflow.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

public class ResilientCacheErrorHandler implements CacheErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ResilientCacheErrorHandler.class);

    private final long logCooldownMillis;
    private final AtomicLong lastWarnEpochMillis = new AtomicLong(0L);

    public ResilientCacheErrorHandler(final Duration logCooldown) {
        this.logCooldownMillis = Math.max(1000L, logCooldown.toMillis());
    }

    @Override
    public void handleCacheGetError(final RuntimeException exception, final Cache cache, final Object key) {
        logThrottled("GET", cache.getName(), key, exception);
    }

    @Override
    public void handleCachePutError(final RuntimeException exception, final Cache cache, final Object key, final Object value) {
        logThrottled("PUT", cache.getName(), key, exception);
    }

    @Override
    public void handleCacheEvictError(final RuntimeException exception, final Cache cache, final Object key) {
        logThrottled("EVICT", cache.getName(), key, exception);
    }

    @Override
    public void handleCacheClearError(final RuntimeException exception, final Cache cache) {
        logThrottled("CLEAR", cache.getName(), "*", exception);
    }

    private void logThrottled(final String op, final String cacheName, final Object key, final RuntimeException ex) {
        long now = System.currentTimeMillis();
        long prev = lastWarnEpochMillis.get();
        if (now - prev >= logCooldownMillis && lastWarnEpochMillis.compareAndSet(prev, now)) {
            log.warn("Redis cache {} failed for [{}::{}] ({}). Falling back to database.",
                    op, cacheName, key, rootMessage(ex));
        }
    }

    private static String rootMessage(final Throwable ex) {
        Throwable cursor = ex;
        while (cursor.getCause() != null) {
            cursor = cursor.getCause();
        }
        return cursor.getMessage() != null ? cursor.getMessage() : cursor.getClass().getSimpleName();
    }
}
