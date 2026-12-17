-- Atomic dual token-bucket rate limiter (RPM + TPM)
-- KEYS[1] = rl:req:{tenantId}
-- KEYS[2] = rl:tok:{tenantId}
-- ARGV[1] = rpmLimit
-- ARGV[2] = tpmLimit
-- ARGV[3] = estimatedTokens
-- ARGV[4] = nowMillis

local rpm = tonumber(ARGV[1])
local tpm = tonumber(ARGV[2])
local estTokens = tonumber(ARGV[3])
local now = tonumber(ARGV[4])
local windowMs = 60000.0

local function refill(key, capacity)
    local data = redis.call('HMGET', key, 'tokens', 'last_ms')
    local tokens = tonumber(data[1])
    local lastMs = tonumber(data[2])
    if tokens == nil or lastMs == nil then
        return capacity
    end
    local elapsed = math.max(0, now - lastMs)
    local refilled = tokens + (elapsed / windowMs) * capacity
    if refilled > capacity then
        refilled = capacity
    end
    return refilled
end

local reqTokens = refill(KEYS[1], rpm)
local tokTokens = refill(KEYS[2], tpm)

if reqTokens < 1 or tokTokens < estTokens then
    local reqWait = 0
    if reqTokens < 1 then
        reqWait = (1 - reqTokens) / (rpm / 60.0)
    end
    local tokWait = 0
    if tokTokens < estTokens then
        tokWait = (estTokens - tokTokens) / (tpm / 60.0)
    end
    local retryAfter = math.ceil(math.max(reqWait, tokWait, 1))
    return {0, math.floor(reqTokens), math.floor(tokTokens), retryAfter}
end

local newReq = reqTokens - 1
local newTok = tokTokens - estTokens

redis.call('HSET', KEYS[1], 'tokens', newReq, 'last_ms', now)
redis.call('EXPIRE', KEYS[1], 120)

redis.call('HSET', KEYS[2], 'tokens', newTok, 'last_ms', now)
redis.call('EXPIRE', KEYS[2], 120)

return {1, math.floor(newReq), math.floor(newTok), 0}
