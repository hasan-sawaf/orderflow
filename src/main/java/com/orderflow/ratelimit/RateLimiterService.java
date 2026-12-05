package com.orderflow.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);
    private static final String KEY_PREFIX = "orderflow:ratelimit:";
    private static final long WINDOW_MILLIS = 60_000L;
    private static final long KEY_TTL_MILLIS = 120_000L;
    private static final int MAX_LOCAL_BUCKETS = 10_000;

    private final RateLimitProperties properties;
    private final StringRedisTemplate redisTemplate;
    @SuppressWarnings("rawtypes")
    private final DefaultRedisScript<List> tokenBucketScript;
    private final Clock clock;

    private final AtomicLong redisCooldownUntilMillis = new AtomicLong(0L);
    private final ConcurrentMap<String, LocalTokenBucket> localBuckets = new ConcurrentHashMap<>();

    @Autowired
    public RateLimiterService(
            final RateLimitProperties properties,
            final ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this(properties, redisTemplateProvider.getIfAvailable(), Clock.systemUTC());
    }

    RateLimiterService(
            final RateLimitProperties properties,
            final StringRedisTemplate redisTemplate,
            final Clock clock) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.tokenBucketScript = new DefaultRedisScript<>();
        this.tokenBucketScript.setLocation(new ClassPathResource("scripts/rate_limit_token_bucket.lua"));
        this.tokenBucketScript.setResultType(List.class);
    }

    public RateLimitResult tryConsume(final String clientKey, final RateLimitPolicy policy) {
        int capacity = properties.limitFor(policy);
        String bucketKey = KEY_PREFIX + policy.name() + ":" + clientKey;

        if (shouldUseRedis()) {
            try {
                return consumeFromRedis(bucketKey, capacity);
            } catch (RuntimeException ex) {
                tripRedisCooldown(ex);
            }
        }
        return consumeFromMemory(bucketKey, capacity);
    }

    private boolean shouldUseRedis() {
        return properties.useRedis()
                && redisTemplate != null
                && clock.millis() >= redisCooldownUntilMillis.get();
    }

    @SuppressWarnings("unchecked")
    private RateLimitResult consumeFromRedis(final String bucketKey, final int capacity) {
        long nowMillis = clock.millis();
        double refillPerMillis = (double) capacity / WINDOW_MILLIS;

        List<Object> raw = redisTemplate.execute(
                tokenBucketScript,
                List.of(bucketKey),
                String.valueOf(capacity),
                String.valueOf(refillPerMillis),
                String.valueOf(nowMillis),
                String.valueOf(KEY_TTL_MILLIS));

        if (raw == null || raw.size() < 4) {
            throw new IllegalStateException("Unexpected Redis rate-limit Lua script result: " + raw);
        }

        boolean allowed = toLong(raw.get(0)) == 1L;
        int remaining = (int) toLong(raw.get(1));
        long resetEpochSeconds = toLong(raw.get(2));
        long retryAfterSeconds = toLong(raw.get(3));

        return new RateLimitResult(allowed, capacity, remaining, resetEpochSeconds, retryAfterSeconds);
    }

    private RateLimitResult consumeFromMemory(final String bucketKey, final int capacity) {
        long nowMillis = clock.millis();
        evictStaleLocalBucketsIfNeeded(nowMillis);

        LocalTokenBucket bucket = localBuckets.computeIfAbsent(
                bucketKey, key -> new LocalTokenBucket(capacity, nowMillis));
        return bucket.tryConsume(capacity, nowMillis);
    }

    private void evictStaleLocalBucketsIfNeeded(final long nowMillis) {
        if (localBuckets.size() < MAX_LOCAL_BUCKETS) {
            return;
        }
        localBuckets.entrySet().removeIf(entry -> nowMillis - entry.getValue().lastAccessMillis() > KEY_TTL_MILLIS);
    }

    private void tripRedisCooldown(final RuntimeException ex) {
        long now = clock.millis();
        long cooldownMillis = Math.max(1000L, properties.redisFailureCooldown().toMillis());
        long previous = redisCooldownUntilMillis.get();
        if (now >= previous && redisCooldownUntilMillis.compareAndSet(previous, now + cooldownMillis)) {
            Throwable root = ex;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            String reason = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
            log.warn("Redis rate limiter unavailable ({}). Falling back to in-memory token bucket for {}s.",
                    reason, cooldownMillis / 1000);
        }
    }

    private static long toLong(final Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }

    private static final class LocalTokenBucket {
        private double tokens;
        private long lastRefillMillis;

        private LocalTokenBucket(final int initialCapacity, final long nowMillis) {
            this.tokens = initialCapacity;
            this.lastRefillMillis = nowMillis;
        }

        private synchronized long lastAccessMillis() {
            return this.lastRefillMillis;
        }

        private synchronized RateLimitResult tryConsume(final int capacity, final long nowMillis) {
            double refillPerMillis = (double) capacity / WINDOW_MILLIS;
            long elapsed = Math.max(0L, nowMillis - lastRefillMillis);
            tokens = Math.min(capacity, tokens + (elapsed * refillPerMillis));
            lastRefillMillis = nowMillis;

            boolean allowed = false;
            long retryAfterSeconds = 0L;
            if (tokens >= 1.0) {
                allowed = true;
                tokens -= 1.0;
            } else {
                double needed = 1.0 - tokens;
                retryAfterSeconds = Math.max(1L, (long) Math.ceil((needed / refillPerMillis) / 1000.0));
            }

            int remaining = Math.max(0, (int) Math.floor(tokens));
            long msToFull = (long) Math.ceil((capacity - tokens) / refillPerMillis);
            long resetEpochSeconds = (long) Math.ceil((nowMillis + msToFull) / 1000.0);

            return new RateLimitResult(allowed, capacity, remaining, resetEpochSeconds, retryAfterSeconds);
        }
    }
}
