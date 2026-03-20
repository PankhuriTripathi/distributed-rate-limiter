--[[
  Token bucket rate limiter — atomic Lua script executed on Redis.

  KEYS[1]  = token bucket key, e.g. "ratelimit:tb:client:api-key-xyz"
  ARGV[1]  = current timestamp in milliseconds
  ARGV[2]  = refill rate: tokens added per second
  ARGV[3]  = burst capacity: max tokens the bucket can hold
  ARGV[4]  = tokens consumed per request (always 1 here)

  Returns:
    [1]  1 if allowed, 0 if denied
    [2]  tokens remaining after this request

  The bucket state is stored as a Redis hash with two fields:
    tokens      — current token count (float stored as string)
    last_refill — timestamp of last refill in milliseconds
--]]

local key             = KEYS[1]
local now             = tonumber(ARGV[1])
local refill_rate     = tonumber(ARGV[2])   -- tokens per second
local burst_capacity  = tonumber(ARGV[3])
local tokens_per_req  = tonumber(ARGV[4])

local bucket = redis.call('HMGET', key, 'tokens', 'last_refill')
local tokens      = tonumber(bucket[1])
local last_refill = tonumber(bucket[2])

if tokens == nil then
    -- First request — initialise bucket at full capacity
    tokens      = burst_capacity
    last_refill = now
end

-- Refill based on elapsed time
local elapsed_seconds = (now - last_refill) / 1000.0
local refill_amount   = elapsed_seconds * refill_rate
tokens = math.min(burst_capacity, tokens + refill_amount)

local allowed   = 0
local remaining = 0

if tokens >= tokens_per_req then
    tokens    = tokens - tokens_per_req
    allowed   = 1
    remaining = math.floor(tokens)
end

-- Persist updated state; TTL = 2× the time to fill from empty
local ttl_ms = math.ceil((burst_capacity / refill_rate) * 2 * 1000)
redis.call('HMSET', key, 'tokens', tokens, 'last_refill', now)
redis.call('PEXPIRE', key, ttl_ms)

return {allowed, remaining}
