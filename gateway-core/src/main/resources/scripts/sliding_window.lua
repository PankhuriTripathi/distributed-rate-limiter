--[[
  Sliding window rate limiter — atomic Lua script executed on Redis.

  KEYS[1]  = rate limit key, e.g. "ratelimit:sw:client:192.168.1.1"
  ARGV[1]  = current timestamp in milliseconds
  ARGV[2]  = window size in milliseconds
  ARGV[3]  = max allowed requests in window
  ARGV[4]  = unique request ID (used as sorted-set member)

  Returns a two-element array:
    [1]  1 if allowed, 0 if denied
    [2]  number of requests remaining after this one

  Why Lua? Redis executes scripts atomically — no other command runs
  between the ZREMRANGEBYSCORE and ZADD, so there is no race between
  concurrent gateway instances. This is the key design decision.
--]]

local key        = KEYS[1]
local now        = tonumber(ARGV[1])
local window_ms  = tonumber(ARGV[2])
local limit      = tonumber(ARGV[3])
local request_id = ARGV[4]

local window_start = now - window_ms

-- Remove all entries older than the window boundary
redis.call('ZREMRANGEBYSCORE', key, 0, window_start)

-- Count how many requests are currently inside the window
local current_count = redis.call('ZCARD', key)

if current_count < limit then
    -- Add this request with score = current timestamp
    redis.call('ZADD', key, now, request_id)
    -- Set TTL slightly longer than the window so Redis cleans up the key
    redis.call('PEXPIRE', key, window_ms + 1000)
    local remaining = limit - current_count - 1
    return {1, remaining}
else
    -- Over limit — do not add, just return denied
    return {0, 0}
end
