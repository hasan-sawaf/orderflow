package com.orderflow.config;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

import java.time.Duration;
import java.util.Collection;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wraps a RedisCacheManager with a lightweight cooldown circuit breaker.
 * When Redis is unreachable, bypasses Redis calls cleanly for the configured cooldown
 * window so requests fall through to SQL Server with zero connection-timeout overhead.
 */
public class CircuitBreakingCacheManager implements CacheManager {

    private static final Logger log = LoggerFactory.getLogger(CircuitBreakingCacheManager.class);

    private final CacheManager delegate;
    private final long cooldownMillis;
    private final AtomicLong openUntilEpochMillis = new AtomicLong(0L);
    private final ConcurrentMap<String, Cache> wrappedCaches = new ConcurrentHashMap<>();

    public CircuitBreakingCacheManager(final CacheManager delegate, final Duration failureCooldown) {
        this.delegate = delegate;
        this.cooldownMillis = Math.max(1000L, failureCooldown.toMillis());
    }

    @Override
    public @Nullable Cache getCache(final String name) {
        return wrappedCaches.computeIfAbsent(name, cacheName -> {
            Cache underlying = delegate.getCache(cacheName);
            return underlying != null ? new CircuitBreakingCache(underlying) : null;
        });
    }

    @Override
    public Collection<String> getCacheNames() {
        return delegate.getCacheNames();
    }

    private boolean isCircuitOpen() {
        return System.currentTimeMillis() < openUntilEpochMillis.get();
    }

    private void tripCircuit(final String operation, final String cacheName, final RuntimeException ex) {
        long now = System.currentTimeMillis();
        long previous = openUntilEpochMillis.get();
        if (now >= previous && openUntilEpochMillis.compareAndSet(previous, now + cooldownMillis)) {
            Throwable root = ex;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            String reason = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
            log.warn("Redis cache {} failed on [{}] ({}). Bypassing Redis cache for {}s.",
                    operation, cacheName, reason, cooldownMillis / 1000);
        }
    }

    private final class CircuitBreakingCache implements Cache {

        private final Cache target;

        private CircuitBreakingCache(final Cache target) {
            this.target = target;
        }

        @Override
        public String getName() {
            return target.getName();
        }

        @Override
        public Object getNativeCache() {
            return target.getNativeCache();
        }

        @Override
        public @Nullable ValueWrapper get(final Object key) {
            if (isCircuitOpen()) {
                return null;
            }
            try {
                return target.get(key);
            } catch (RuntimeException ex) {
                tripCircuit("GET", target.getName(), ex);
                return null;
            }
        }

        @Override
        public <T> @Nullable T get(final Object key, final @Nullable Class<T> type) {
            if (isCircuitOpen()) {
                return null;
            }
            try {
                return target.get(key, type);
            } catch (RuntimeException ex) {
                tripCircuit("GET", target.getName(), ex);
                return null;
            }
        }

        @Override
        public <T> @Nullable T get(final Object key, final Callable<T> valueLoader) {
            if (isCircuitOpen()) {
                return loadDirect(valueLoader);
            }
            try {
                return target.get(key, valueLoader);
            } catch (ValueRetrievalException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                tripCircuit("GET", target.getName(), ex);
                return loadDirect(valueLoader);
            }
        }

        @Override
        public void put(final Object key, final @Nullable Object value) {
            if (isCircuitOpen()) {
                return;
            }
            try {
                target.put(key, value);
            } catch (RuntimeException ex) {
                tripCircuit("PUT", target.getName(), ex);
            }
        }

        @Override
        public void evict(final Object key) {
            if (isCircuitOpen()) {
                return;
            }
            try {
                target.evict(key);
            } catch (RuntimeException ex) {
                tripCircuit("EVICT", target.getName(), ex);
            }
        }

        @Override
        public void clear() {
            if (isCircuitOpen()) {
                return;
            }
            try {
                target.clear();
            } catch (RuntimeException ex) {
                tripCircuit("CLEAR", target.getName(), ex);
            }
        }

        private <T> T loadDirect(final Callable<T> valueLoader) {
            try {
                return valueLoader.call();
            } catch (Exception ex) {
                throw new ValueRetrievalException("fallback", valueLoader, ex);
            }
        }
    }
}
