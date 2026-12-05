-- Atomic Token-Bucket Rate Limiter for OrderFlow
-- KEYS[1] = bucket key (e.g., orderflow:ratelimit:WRITE:127.0.0.1)
-- ARGV[1] = bucket capacity (max burst tokens)
-- ARGV[2] = refill rate in tokens per millisecond (capacity / 60000.0)
-- ARGV[3] = current timestamp in epoch milliseconds
-- ARGV[4] = idle key expiration in milliseconds
-- Returns: { allowed (1 or 0), remaining, resetEpochSeconds, retryAfterSeconds }

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill_per_ms = tonumber(ARGV[2])
local now_ms = tonumber(ARGV[3])
local ttl_ms = tonumber(ARGV[4])

local data = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(data[1])
local last_ts = tonumber(data[2])

if tokens == nil or last_ts == nil then
    tokens = capacity
    last_ts = now_ms
else
    local elapsed = math.max(0, now_ms - last_ts)
    tokens = math.min(capacity, tokens + (elapsed * refill_per_ms))
    last_ts = now_ms
end

local allowed = 0
local retry_after_sec = 0
if tokens >= 1.0 then
    allowed = 1
    tokens = tokens - 1.0
else
    local needed = 1.0 - tokens
    retry_after_sec = math.max(1, math.ceil((needed / refill_per_ms) / 1000.0))
end

local remaining = math.max(0, math.floor(tokens))
local ms_to_full = math.ceil((capacity - tokens) / refill_per_ms)
local reset_epoch_sec = math.ceil((now_ms + ms_to_full) / 1000.0)

redis.call('HSET', key, 'tokens', tostring(tokens), 'ts', tostring(last_ts))
redis.call('PEXPIRE', key, ttl_ms)

return { allowed, remaining, reset_epoch_sec, retry_after_sec }
