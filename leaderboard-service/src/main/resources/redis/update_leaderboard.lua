-- Atomic leaderboard deduplication & multi-board score update script.
-- KEYS[1] = processed:lb:{eventId}
-- KEYS[2] = lb:{gameId}:global
-- KEYS[3] = lb:{gameId}:region:{region}
-- KEYS[4] = lb:{gameId}:season:{seasonId}
-- ARGV[1] = dedup TTL seconds (604800)
-- ARGV[2] = secondsSinceEpoch2026 (0..134217727)
-- ARGV[3] = player count N
-- ARGV[4..] = pairs of (playerId, scoreDelta)

local SHIFT = 134217728       -- 2^27
local MAX_TIME_BITS = 134217727 -- 2^27 - 1
local MAX_POINTS = 67108863   -- 2^26 - 1 (stays strictly inside IEEE-754 53-bit exact integer range)

local inserted = redis.call('SET', KEYS[1], '1', 'NX', 'EX', tonumber(ARGV[1]))
if not inserted then
    return 0
end

local ts = tonumber(ARGV[2])
if ts < 0 or ts > MAX_TIME_BITS then
    return redis.error_reply('ERR timestamp out of 2026 epoch bounds')
end

local count = tonumber(ARGV[3])
local idx = 4
for i = 1, count do
    local playerId = ARGV[idx]
    local delta = tonumber(ARGV[idx + 1])
    idx = idx + 2

    local existingGlobal = redis.call('ZSCORE', KEYS[2], playerId)
    local currentPoints = 0
    if existingGlobal then
        currentPoints = math.floor(tonumber(existingGlobal) / SHIFT)
    end

    local newPoints = currentPoints + delta
    if newPoints < 0 then
        newPoints = 0
    end
    if newPoints > MAX_POINTS then
        return redis.error_reply('ERR points exceed 2^26-1 composite score limit')
    end

    local encoded = (newPoints * SHIFT) + (MAX_TIME_BITS - ts)
    redis.call('ZADD', KEYS[2], encoded, playerId)
    redis.call('ZADD', KEYS[3], encoded, playerId)

    -- Seasonal leaderboard tracks points accumulated in that specific season
    local existingSeason = redis.call('ZSCORE', KEYS[4], playerId)
    local currentSeasonPoints = 0
    if existingSeason then
        currentSeasonPoints = math.floor(tonumber(existingSeason) / SHIFT)
    end
    local newSeasonPoints = currentSeasonPoints + delta
    if newSeasonPoints < 0 then
        newSeasonPoints = 0
    end
    if newSeasonPoints > MAX_POINTS then
        return redis.error_reply('ERR seasonal points exceed 2^26-1 composite score limit')
    end
    local encodedSeason = (newSeasonPoints * SHIFT) + (MAX_TIME_BITS - ts)
    redis.call('ZADD', KEYS[4], encodedSeason, playerId)
end

return 1
