-- Atomic monthly token budget reservation
-- KEYS[1] = budget:tokens:{tenantId}:{yyyy-MM}
-- ARGV[1] = estimatedTokens
-- ARGV[2] = monthlyLimit
-- ARGV[3] = ttlSeconds

local estimated = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local ttl = tonumber(ARGV[3])

local current = tonumber(redis.call('GET', KEYS[1]) or '0')
if (current + estimated) > limit then
    local pct = math.floor((current * 100) / limit)
    return {0, current, pct}
end

local newTotal = redis.call('INCRBY', KEYS[1], estimated)
redis.call('EXPIRE', KEYS[1], ttl)
local pct = math.floor((newTotal * 100) / limit)
return {1, newTotal, pct}
