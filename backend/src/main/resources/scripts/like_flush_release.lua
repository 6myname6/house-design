-- 点赞计数延迟回写后的防抖标记释放脚本（C-13）
-- KEYS[1] = like:version:{postId}          计数变更版本号（String）
-- KEYS[2] = like:flush:scheduled:{postId}  延迟回写防抖标记（String）
-- ARGV[1] = flushedVersion                 本次回写时读取到的版本号
-- 返回：1=版本未变化，已释放标记；0=版本已变化，保留标记由消费端重排延迟消息
local current = redis.call('GET', KEYS[1])
if current and current == ARGV[1] then
    redis.call('DEL', KEYS[2])
    return 1
end
return 0
