-- 点赞/取消点赞原子切换脚本（C-13）
-- KEYS[1] = like:user:{userId}      用户已点赞帖子集合（Set，member=postId）
-- KEYS[2] = like:count:{postId}     帖子实时点赞计数（String）
-- KEYS[3] = like:version:{postId}   计数变更版本号（String）
-- KEYS[4] = like:hot                对账候选热帖集合（ZSet，member=postId，score=操作时间毫秒）
-- ARGV[1] = postId                  帖子 ID
-- ARGV[2] = initCount               计数键缺失时的回填值（来自 t_post.like_count）
-- ARGV[3] = nowMillis               当前毫秒时间戳
-- 返回：{liked, count, version}，liked=1 已赞 / 0 未赞
local postId = ARGV[1]
local initCount = tonumber(ARGV[2]) or 0
local nowMillis = ARGV[3]

-- 计数键缺失时用数据库冗余计数初始化；Lua 串行执行，后续并发请求不会重复覆盖
if redis.call('EXISTS', KEYS[2]) == 0 then
    redis.call('SET', KEYS[2], initCount)
end

local liked
if redis.call('SISMEMBER', KEYS[1], postId) == 1 then
    -- 已赞 → 取消：移除集合成员并递减计数（下限 0，防脏数据为负）
    redis.call('SREM', KEYS[1], postId)
    local count = redis.call('DECR', KEYS[2])
    if count < 0 then
        redis.call('SET', KEYS[2], 0)
    end
    liked = 0
else
    -- 未赞 → 点赞：加入集合成员并递增计数
    redis.call('SADD', KEYS[1], postId)
    redis.call('INCR', KEYS[2])
    liked = 1
end

-- 版本号递增：延迟回写与对账用于版本保护，避免旧值覆盖新值
local version = redis.call('INCR', KEYS[3])
-- 记录热帖，供定时对账扫描
redis.call('ZADD', KEYS[4], nowMillis, postId)
local count = tonumber(redis.call('GET', KEYS[2]))
return { liked, count, version }
