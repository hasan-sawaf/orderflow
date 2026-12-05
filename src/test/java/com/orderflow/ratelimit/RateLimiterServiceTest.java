package com.orderflow.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RateLimiterServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Test
    void inMemoryBucketAllowsUpToCapacityThenRejects() {
        RateLimitProperties props = new RateLimitProperties(
                true, "memory", false, 3, 2, 1, Duration.ofSeconds(30), List.of());
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
        RateLimiterService service = new RateLimiterService(props, null, fixedClock);

        RateLimitResult first = service.tryConsume("127.0.0.1", RateLimitPolicy.WRITE);
        RateLimitResult second = service.tryConsume("127.0.0.1", RateLimitPolicy.WRITE);
        RateLimitResult third = service.tryConsume("127.0.0.1", RateLimitPolicy.WRITE);

        assertThat(first.allowed()).isTrue();
        assertThat(first.remaining()).isEqualTo(1);
        assertThat(second.allowed()).isTrue();
        assertThat(second.remaining()).isZero();
        assertThat(third.allowed()).isFalse();
        assertThat(third.retryAfterSeconds()).isGreaterThanOrEqualTo(1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void usesRedisLuaScriptWhenRedisIsAvailable() {
        RateLimitProperties props = new RateLimitProperties(
                true, "redis", false, 100, 30, 15, Duration.ofSeconds(30), List.of());
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
        RateLimiterService service = new RateLimiterService(props, redisTemplate, fixedClock);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(List.of(1L, 14L, 1796212860L, 0L));

        RateLimitResult result = service.tryConsume("10.0.0.1", RateLimitPolicy.ORDER_CREATE);

        assertThat(result.allowed()).isTrue();
        assertThat(result.limit()).isEqualTo(15);
        assertThat(result.remaining()).isEqualTo(14);
        assertThat(result.retryAfterSeconds()).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToInMemoryAndRespectsCooldownWhenRedisFails() {
        RateLimitProperties props = new RateLimitProperties(
                true, "redis", false, 10, 2, 1, Duration.ofSeconds(30), List.of());
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
        RateLimiterService service = new RateLimiterService(props, redisTemplate, fixedClock);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Connection refused"));

        RateLimitResult first = service.tryConsume("127.0.0.1", RateLimitPolicy.ORDER_CREATE);
        RateLimitResult second = service.tryConsume("127.0.0.1", RateLimitPolicy.ORDER_CREATE);

        // First call fell back to memory and consumed the 1 allowed token; second call rejected without retrying Redis
        assertThat(first.allowed()).isTrue();
        assertThat(second.allowed()).isFalse();
        verify(redisTemplate, times(1)).execute(any(RedisScript.class), anyList(), any(), any(), any(), any());
    }
}
