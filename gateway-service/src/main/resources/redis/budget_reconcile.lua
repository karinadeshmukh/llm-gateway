-- Atomic budget reconciliation after LLM response completes or fails
-- KEYS[1] = budget:tokens:{tenantId}:{yyyy-MM}
-- ARGV[1] = reservedTokens
-- ARGV[2] = actualTokens
-- ARGV[3] = ttlSeconds

local reserved = tonumber(ARGV[1])
local actual = tonumber(ARGV[2])
local ttl = tonumber(ARGV[3])
local delta = actual - reserved

local newTotal = redis.call('INCRBY', KEYS[1], delta)
if newTotal < 0 then
    redis.call('SET', KEYS[1], 0)
    newTotal = 0
end
redis.call('EXPIRE', KEYS[1], ttl)
return newTotal
